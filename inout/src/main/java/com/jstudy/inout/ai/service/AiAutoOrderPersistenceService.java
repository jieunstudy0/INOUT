package com.jstudy.inout.ai.service;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.dashboard.service.DashboardService;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.entity.OrderType;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.Vendor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import com.jstudy.inout.stock.service.ItemCostService;


@Slf4j
@Service
@RequiredArgsConstructor
public class AiAutoOrderPersistenceService {

    private static final String MEMO_PREFIX = "AI 자동 분석에 의해 생성된 입고 요청 초안입니다.";
    private static final String RULE_MEMO_PREFIX = "AI 응답을 받지 못해 규칙 계산(안전재고 + 7일 출고 − 현재 재고)으로 만든 입고 요청 초안입니다.";

    private final OrderRequestRepository orderRequestRepository;
    private final UserRepository userRepository;
    private final DashboardService dashboardService;
    private final ItemCostService itemCostService;

    /**
     * AI 추천을 공급처별 초안으로 저장한다. 공급처는 상품의 기본 공급처(자체 공장, 없거나 중단이면 주 협력사)이고,
     * 공급처가 다른 상품은 다른 초안이 된다. 공장 초안은 승인하면 생산 요청(생산 대기)이 된다.
     * @return 만든 초안 수
     */
    @Transactional
    public int saveDraftOrder(Map<Long, Item> itemMap,
            List<AiAutoOrderService.AiOrderRecommendation> recommendations, boolean ruleBased) {

        // 협력사 id(없으면 null) → 그 협력사 상품 추천. 넣은 순서를 지켜 초안 순서가 매번 같게
        Map<Long, List<AiAutoOrderService.AiOrderRecommendation>> byVendor = new java.util.LinkedHashMap<>();
        Map<Long, Vendor> vendors = new java.util.HashMap<>();
        for (AiAutoOrderService.AiOrderRecommendation rec : recommendations) {
            Item item = itemMap.get(rec.itemId());
            if (item == null) {
                log.warn("[AI 자동 발주] 추천된 itemId={}에 해당하는 품목 없음. 건너뜀.", rec.itemId());
                continue;
            }
            if (rec.recommendQty() <= 0) {
                log.warn("[AI 자동 발주] itemId={}의 추천 수량({})이 유효하지 않음. 건너뜀.",
                        rec.itemId(), rec.recommendQty());
                continue;
            }
            Vendor supplier = item.defaultSupplier();
            Long vendorId = supplier == null ? null : supplier.getId();
            vendors.putIfAbsent(vendorId, supplier);
            byVendor.computeIfAbsent(vendorId, k -> new java.util.ArrayList<>()).add(rec);
        }

        if (byVendor.isEmpty()) {
            log.warn("[AI 자동 발주] 유효한 추천 항목이 없어 발주 초안을 생성하지 않습니다.");
            return 0;
        }

        List<User> admins = userRepository.findAdminUsersSortedById(PageRequest.of(0, 1));
        if (admins.isEmpty()) {
            log.error("[AI 자동 발주] ROLE_ADMIN 사용자가 DB에 없어 자동 발주 초안을 저장할 수 없습니다.");
            throw new InoutException(ErrorCode.SYSTEM_ADMIN_MISSING);
        }
        User adminUser = admins.get(0);

        ItemCostService.Costs costs = itemCostService.costsOf(itemMap.values());
        int saved = 0;
        for (Map.Entry<Long, List<AiAutoOrderService.AiOrderRecommendation>> group : byVendor.entrySet()) {
            Vendor vendor = vendors.get(group.getKey());
            List<AiAutoOrderService.AiOrderRecommendation> recs = group.getValue();
            long totalPrice = 0L;
            for (AiAutoOrderService.AiOrderRecommendation rec : recs) {
                totalPrice += (long) rec.recommendQty() * itemMap.get(rec.itemId()).getUnitPrice();
            }

            Item firstItem = itemMap.get(recs.get(0).itemId());
            String source = ruleBased ? "(규칙 계산)" : "(AI 제안)";
            String representativeTitle = Vendor.nameOf(vendor) + " · " + (recs.size() > 1
                    ? firstItem.getName() + " 외 " + (recs.size() - 1) + "건 " + source
                    : firstItem.getName() + " " + source);
            String memo = (ruleBased ? RULE_MEMO_PREFIX : MEMO_PREFIX) + " [" + representativeTitle + "]";

            OrderRequest order = OrderRequest.builder()
                    .requestUser(adminUser)
                    .status(OrderStatus.REQUESTED)
                    .orderType(OrderType.HQ_PURCHASE)
                    .vendor(vendor)
                    .productionStage(Vendor.isFactory(vendor) ? com.jstudy.inout.order.entity.ProductionStage.WAITING : null)
                    .totalPrice(totalPrice)
                    .requestDate(LocalDateTime.now())
                    .memo(memo)
                    .receiverName("(AI 초안)")
                    .receiverPhone("미정")
                    .destinationAddress("미정 - 발주 확정 전 수정 필요")
                    .build();

            for (AiAutoOrderService.AiOrderRecommendation rec : recs) {
                Item item = itemMap.get(rec.itemId());
                order.getOrderDetails().add(OrderDetail.builder()
                        .orderRequest(order)
                        .item(item)
                        .requestQuantity(rec.recommendQty())
                        .itemPriceSnapshot(item.getUnitPrice())
                        .unitCost(costs.of(item, vendor))
                        .status(OrderDetailStatus.WAITING)
                        .isAiSuggested(true)
                        .aiReason(rec.reason())
                        .build());
            }
            orderRequestRepository.save(order);
            saved++;
            log.info("[AI 자동 발주] 초안 저장: {} (품목 {}개, 합계 {}원)",
                    Vendor.nameOf(vendor), recs.size(), String.format("%,d", totalPrice));
        }

        safeEvictDashboardSummary();
        return saved;
    }

    /**
     * Redis 장애 시 캐시 무효화 실패가 발주 초안 저장 트랜잭션을 롤백하지 않도록 격리한다.
     */
    private void safeEvictDashboardSummary() {
        try {
            dashboardService.evictDashboardSummary();
        } catch (RuntimeException ex) {
            log.warn("[AI 자동 발주] 대시보드 캐시 무효화 실패(무시). Redis 미가용해도 발주 초안은 유지됩니다. cause={}",
                    ex.getMessage());
        }
    }
}
