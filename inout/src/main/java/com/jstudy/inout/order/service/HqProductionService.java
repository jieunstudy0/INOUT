package com.jstudy.inout.order.service;

import com.jstudy.inout.common.config.CacheConfig;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.delivery.service.DeliveryService;
import com.jstudy.inout.order.dto.ProductionShipRequest;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 자체 공장 생산 요청의 단계: 생산 대기 → 생산 중 → 공장 출고 → (입고 검수는 {@link HqInboundService}).
 * 공장 계정은 두지 않고, 본사 담당자가 공장 연락을 받아 단계를 넘긴다.
 * 본사로 오는 배송은 [공장 출고] 때 시작한다 — 아직 만들지도 않은 물건이 '배송 중'으로 보이지 않게.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HqProductionService {

    private final OrderRequestRepository orderRequestRepository;
    private final DeliveryService deliveryService;
    private final EntityManager entityManager;

    /** [생산 시작] */
    @Transactional
    public void start(Long orderId, Long adminId) {
        OrderRequest order = lock(orderId);
        if (order.isProduction() && order.getVendor().isPaused()) {
            throw new InoutException(ErrorCode.HQ_PURCHASE_INVALID, "'" + order.vendorName()
                    + "'은(는) 생산 중단 중입니다. 생산을 재개하거나, 기다릴 수 없으면 [생산 불가]로 닫고 협력사에 요청해 주세요.");
        }
        order.startProduction(LocalDateTime.now());
        log.info("[생산 요청] #{} 생산 시작, by={}", orderId, adminId);
    }

    /** [공장 출고] — 만든 품목마다 로트 번호를 적고 본사 창고로 가는 배송을 시작한다 */
    @Transactional
    @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    public void ship(Long orderId, Long adminId, ProductionShipRequest request) {
        OrderRequest order = lock(orderId);

        // 1) 품목을 모두 먼저 검사한다 — 하나라도 틀리면 아무것도 바꾸지 않는다
        Map<Long, ProductionShipRequest.Line> lines = new HashMap<>();
        for (ProductionShipRequest.Line line : request.items()) {
            if (lines.put(line.orderDetailId(), line) != null) {
                throw new InoutException(ErrorCode.HQ_PURCHASE_INVALID, "같은 품목이 두 번 들어 있습니다.");
            }
        }
        List<OrderDetail> made = order.getOrderDetails().stream()
                .filter(d -> d.getStatus() == OrderDetailStatus.APPROVED).toList();
        LocalDate today = LocalDate.now();
        for (OrderDetail d : made) {
            ProductionShipRequest.Line line = lines.get(d.getOrderDetailId());
            if (line == null || line.lotNo() == null || line.lotNo().isBlank()) {
                throw new InoutException(ErrorCode.HQ_PURCHASE_INVALID, "'" + d.getItem().getName() + "'의 로트 번호를 입력해 주세요.");
            }
            if (line.expiryDate() != null && line.expiryDate().isBefore(today)) {
                throw new InoutException(ErrorCode.HQ_PURCHASE_INVALID, "'" + d.getItem().getName() + "'의 유통기한이 이미 지났습니다. 날짜를 확인해 주세요.");
            }
        }
        if (lines.size() != made.size()) {
            throw new InoutException(ErrorCode.HQ_PURCHASE_INVALID, "이 생산 요청에 없는 품목이 들어 있습니다.");
        }

        // 2) 변경
        order.shipFromFactory(LocalDateTime.now());
        for (OrderDetail d : made) {
            ProductionShipRequest.Line line = lines.get(d.getOrderDetailId());
            d.recordLot(line.lotNo().trim(), line.expiryDate());
        }
        deliveryService.startHqInbound(order);
        log.info("[생산 요청] #{} 공장 출고, 품목 {}개, by={}", orderId, made.size(), adminId);
    }

    /**
     * [생산 불가] — 공장이 만들 수 없어 요청을 닫는다. 주문 중 수량에서도 빠진다.
     * 협력사 주문은 돈이 나가므로 자동으로 만들지 않고, 화면이 같은 상품·수량을 채운 입고 요청을 열어 사람이 확인하고 보낸다.
     */
    @Transactional
    @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    public void cancel(Long orderId, Long adminId, String reason) {
        lock(orderId).cancelProduction("생산 불가: " + reason.trim(), LocalDateTime.now());
        log.info("[생산 요청] #{} 생산 불가로 닫음, by={}", orderId, adminId);
    }

    /** 잠근 뒤 최신 값을 다시 읽는다: 두 번 눌러도 단계가 한 번만 넘어가게 */
    private OrderRequest lock(Long orderId) {
        OrderRequest order = orderRequestRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.ORDER_NOT_FOUND));
        entityManager.refresh(order, LockModeType.PESSIMISTIC_WRITE);
        return order;
    }
}
