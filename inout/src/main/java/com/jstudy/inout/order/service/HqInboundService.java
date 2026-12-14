package com.jstudy.inout.order.service;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.config.CacheConfig;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.delivery.dto.DeliveryDto;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.StockReceivingHistory;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockReceivingHistoryRepository;
import com.jstudy.inout.stock.service.ItemCostService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 본사 구매 발주(AI 발주 초안)의 창고 입고.
 *
 * <p>매장 발주는 본사 재고가 매장으로 나가고 매장이 [수령 확인]을 누른다.
 * 본사 구매 발주는 반대로 협력사 물건이 본사 중앙창고로 들어온다.
 * 승인하면 협력사 → 본사 창고 배송이 만들어지고, 도착해 [입고 완료]를 누르면 승인한 수량만큼 본사 재고가 늘고
 * 입고 이력이 남는다. (예전에는 배송만 '완료'로 바뀌고 본사 재고는 그대로였다)
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class HqInboundService {

    private final DeliveryRepository deliveryRepository;
    private final OrderRequestRepository orderRequestRepository;
    private final ItemRepository itemRepository;
    private final StockReceivingHistoryRepository receivingHistoryRepository;
    private final UserRepository userRepository;
    private final EntityManager entityManager;
    private final ItemCostService itemCostService;

    /** 협력사 물건이 본사 창고에 도착했다: 승인한 품목 수량만큼 본사 재고를 늘리고 입고를 마친다. */
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.STOCK_ALERTS, allEntries = true),
            @CacheEvict(value = CacheConfig.STOCK_LIST, allEntries = true),
            @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    })
    public DeliveryDto.DetailResponse receive(Long orderId, Long adminId) {
        return receive(orderId, adminId, null);
    }

    /**
     * 협력사 물건을 검수해 입고한다.
     * @param received 품목(orderDetailId)별 실제 받은 수량. null이면 승인 수량 그대로 받은 것으로 본다 ([배송 관리]의 [완료])
     */
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.STOCK_ALERTS, allEntries = true),
            @CacheEvict(value = CacheConfig.STOCK_LIST, allEntries = true),
            @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    })
    public DeliveryDto.DetailResponse receive(Long orderId, Long adminId, java.util.Map<Long, Integer> received) {
        return receive(orderId, adminId, received, false);
    }

    /**
     * 협력사 물건을 본사 창고에 받는다. 여러 번 나눠 받을 수 있다.
     * - 이번에 받은 만큼만 본사 재고를 늘리고, 품목마다 지금까지 받은 수량을 더해 둔다.
     * - 모든 품목을 다 받았거나 closeRemaining(남은 수량 취소)이면 입고 완료(COMPLETED)로 닫는다.
     * - 덜 받았고 남은 수량을 기다리면 입고 대기로 남겨, 나중에 남은 수량을 더 받을 수 있다.
     */
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.STOCK_ALERTS, allEntries = true),
            @CacheEvict(value = CacheConfig.STOCK_LIST, allEntries = true),
            @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    })
    public DeliveryDto.DetailResponse receive(Long orderId, Long adminId, java.util.Map<Long, Integer> received,
                                              boolean closeRemaining) {
        return receive(orderId, adminId, received, closeRemaining, java.util.Map.of());
    }

    /** 생산 요청을 받을 때 품목마다 적는 로트 번호(필수)와 유통기한(선택) */
    public record Lot(String lotNo, java.time.LocalDate expiryDate) {
        String cleanLotNo() {
            return lotNo == null || lotNo.isBlank() ? null : lotNo.trim();
        }
    }

    /** 입고 때 적은 로트가 있으면 그것, 없으면 공장 출고 때 적은 로트 ([배송 관리]의 [완료]처럼 로트를 안 보내는 길도 있다) */
    private static Lot lotOf(OrderDetail d, java.util.Map<Long, Lot> lots) {
        Lot given = lots.get(d.getOrderDetailId());
        return given != null && given.cleanLotNo() != null ? given : new Lot(d.getLotNo(), d.getExpiryDate());
    }

    /** lots: 품목(orderDetailId)별 로트. 자체 공장 생산 요청이면 받은 품목마다 (출고 때든 입고 때든) 로트 번호가 있어야 한다 */
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.STOCK_ALERTS, allEntries = true),
            @CacheEvict(value = CacheConfig.STOCK_LIST, allEntries = true),
            @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    })
    public DeliveryDto.DetailResponse receive(Long orderId, Long adminId, java.util.Map<Long, Integer> received,
                                              boolean closeRemaining, java.util.Map<Long, Lot> lots) {
        Delivery delivery = deliveryRepository.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> notShippedYet(orderId));
        OrderRequest order = delivery.getOrderRequest();
        if (!order.isHqPurchase()) {
            throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS, "본사 구매 발주만 창고 입고로 처리할 수 있습니다.");
        }
        // 잠금을 잡은 뒤에 확인한다: 두 번 눌러도 재고가 두 번 늘지 않게
        if (delivery.isReceived() || delivery.getStatus() == DeliveryStatus.COMPLETED
                || order.getStatus() == OrderStatus.COMPLETED) {
            throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS, "이미 입고 처리된 발주입니다.");
        }
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new InoutException(ErrorCode.ADMIN_NOT_FOUND));

        // 데드락을 피하려고 상품 id 오름차순으로 잠근다
        List<OrderDetail> approved = order.getOrderDetails().stream()
                .filter(d -> d.getStatus() == OrderDetailStatus.APPROVED)
                .sorted(Comparator.comparing(d -> d.getItem().getItemId()))
                .toList();
        if (approved.isEmpty()) {
            throw new InoutException(ErrorCode.INVALID_ORDER_STATUS, "입고할 승인 품목이 없습니다.");
        }

        // 1) 모든 줄을 먼저 검사한다 — 하나라도 틀리면 아무것도 바꾸지 않는다 (돈·재고 규칙)
        java.util.Map<Long, Integer> qtyByDetail = resolveReceivedQuantities(approved, received);

        int total = qtyByDetail.values().stream().mapToInt(Integer::intValue).sum();
        if (total == 0 && !closeRemaining) {
            throw new InoutException(ErrorCode.INVALID_RECEIVED_QUANTITY,
                    "받은 수량을 1개 이상 입력하거나, 더 들어오지 않으면 [남은 수량 취소]를 골라 주세요.");
        }

        // 자체 공장 생산 요청: 받은 품목마다 로트 번호 필수, 유통기한은 오늘 이후만 (먼저 검사, 하나라도 틀리면 아무것도 안 바꿈)
        boolean production = order.isProduction();
        if (production) {
            java.time.LocalDate today = java.time.LocalDate.now();
            for (OrderDetail d : approved) {
                if (qtyByDetail.get(d.getOrderDetailId()) == 0) {
                    continue;
                }
                Lot lot = lotOf(d, lots);
                if (lot.cleanLotNo() == null) {
                    throw new InoutException(ErrorCode.INVALID_RECEIVED_QUANTITY,
                            "'" + d.getItem().getName() + "'의 로트 번호를 입력해 주세요. 공장에서 만든 물건은 로트 번호로 추적합니다.");
                }
                if (lot.expiryDate() != null && lot.expiryDate().isBefore(today)) {
                    throw new InoutException(ErrorCode.INVALID_RECEIVED_QUANTITY,
                            "'" + d.getItem().getName() + "'의 유통기한이 이미 지났습니다. 날짜를 확인해 주세요.");
                }
            }
        }

        // 나눠 받기를 허용하지 않은 요청: 덜 왔으면 기다릴 수 없고, 받은 만큼만 입고하고 닫아야 한다
        if (!order.allowsPartialInbound() && !closeRemaining
                && approved.stream().anyMatch(d -> qtyByDetail.get(d.getOrderDetailId()) < d.inboundRemaining())) {
            throw new InoutException(ErrorCode.INVALID_RECEIVED_QUANTITY,
                    "이 입고 요청은 나눠 받지 않기로 했습니다. 덜 왔으면 [남은 수량 취소]를 골라 받은 만큼만 입고해 주세요.");
        }

        // 2) 전부 통과했을 때만 재고를 늘린다. 원가는 요청할 때 값이고, 그때 몰랐으면 지금 적혀 있는 값이다
        ItemCostService.Costs costs = itemCostService.costsOf(approved.stream().map(OrderDetail::getItem).toList());
        for (OrderDetail detail : approved) {
            int qty = qtyByDetail.get(detail.getOrderDetailId());
            detail.addInbound(qty);
            if (qty == 0) {
                continue; // 이번에 안 온 품목은 재고·입고 이력을 남기지 않는다
            }
            Item item = itemRepository.findByIdWithLock(detail.getItem().getItemId())
                    .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));
            entityManager.refresh(item, LockModeType.PESSIMISTIC_WRITE);
            detail.fillUnitCost(costs.of(item, order.getVendor()));
            item.receiveStock(qty, detail.getUnitCost());
            Lot lot = production ? lotOf(detail, lots) : null;
            String memo = (production ? "공장 생산 입고 (생산 요청 #" : "협력사 입고 (본사 구매 발주 #") + order.getId() + ")"
                    + (detail.inboundReceived() < detail.getRequestQuantity() || qty < detail.getRequestQuantity()
                        ? " — 발주 " + detail.getRequestQuantity() + "개 중 이번 " + qty + "개 · 누적 " + detail.inboundReceived() + "개"
                        : "")
                    + (lot == null ? "" : " · 로트 " + lot.cleanLotNo()
                        + (lot.expiryDate() == null ? "" : " · 유통기한 " + lot.expiryDate()));
            receivingHistoryRepository.save(StockReceivingHistory.builder()
                    .item(item).user(admin).receivingQuantity(qty).resultStock(item.getCurrentStock())
                    .unitCost(detail.getUnitCost())
                    .memo(memo.length() > 255 ? memo.substring(0, 255) : memo)
                    .lotNo(lot == null ? null : lot.cleanLotNo())
                    .expiryDate(lot == null ? null : lot.expiryDate())
                    .build());
        }

        long remainingLines = approved.stream().filter(d -> d.inboundRemaining() > 0).count();
        if (remainingLines == 0 || closeRemaining) {
            // 다 받았거나, 남은 수량은 더 들어오지 않는다고 정했으면 입고를 닫는다
            delivery.confirmReceipt(admin, LocalDateTime.now());
            order.updateStatus(OrderStatus.COMPLETED);
        }
        log.info("[본사 입고] 발주 #{} 이번 {}개 입고, 남은 품목 {}개, {}", order.getId(), total, remainingLines,
                remainingLines == 0 ? "입고 완료" : closeRemaining ? "남은 수량 취소 · 입고 완료" : "남은 수량 기다리는 중");
        return DeliveryDto.from(delivery);
    }

    /** 아직 오고 있는 물건이 없을 때 무엇을 먼저 해야 하는지 알려 준다 */
    private InoutException notShippedYet(Long orderId) {
        OrderRequest order = orderRequestRepository.findById(orderId).filter(OrderRequest::isHqPurchase).orElse(null);
        if (order == null) {
            return new InoutException(ErrorCode.DELIVERY_NOT_FOUND);
        }
        return new InoutException(ErrorCode.INVALID_ORDER_STATUS, order.isProduction()
                ? "아직 공장에서 출고하지 않은 생산 요청입니다. [공장 출고] 뒤에 입고할 수 있습니다."
                : "아직 협력사가 수락하지 않은 입고 요청입니다. [협력사 수락] 뒤에 입고할 수 있습니다.");
    }

    /** 승인 품목마다 이번에 받은 수량을 정한다. 입력이 없으면 남은 수량 전부. 0 ~ 남은 수량만 허용, 이 발주에 없는 품목은 거절. */
    static java.util.Map<Long, Integer> resolveReceivedQuantities(List<OrderDetail> approved, java.util.Map<Long, Integer> received) {
        java.util.Map<Long, Integer> result = new java.util.HashMap<>();
        if (received != null) {
            java.util.Set<Long> approvedIds = new java.util.HashSet<>();
            approved.forEach(d -> approvedIds.add(d.getOrderDetailId()));
            for (Long id : received.keySet()) {
                if (!approvedIds.contains(id)) {
                    throw new InoutException(ErrorCode.INVALID_RECEIVED_QUANTITY, "이 발주에서 승인한 품목이 아닙니다.");
                }
            }
        }
        for (OrderDetail detail : approved) {
            // int와 Integer를 섞으면 자동 언박싱으로 null에서 NPE가 나므로 둘 다 Integer로 맞춘다
            Integer qty = received == null ? Integer.valueOf(detail.inboundRemaining()) : received.get(detail.getOrderDetailId());
            if (qty == null) {
                throw new InoutException(ErrorCode.INVALID_RECEIVED_QUANTITY, "승인한 품목마다 받은 수량을 입력해 주세요.");
            }
            if (qty < 0 || qty > detail.inboundRemaining()) {
                throw new InoutException(ErrorCode.INVALID_RECEIVED_QUANTITY,
                        detail.getItem().getName() + "의 받은 수량은 0개 이상, 남은 수량(" + detail.inboundRemaining() + "개) 이하로 입력해 주세요.");
            }
            result.put(detail.getOrderDetailId(), qty);
        }
        return result;
    }
}
