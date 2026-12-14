package com.jstudy.inout.order.service;

import com.jstudy.inout.common.config.CacheConfig;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.delivery.service.DeliveryService;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 협력사에 보낸 입고 요청의 답: 수락 → 배송 시작 → (입고 검수는 {@link HqInboundService}), 거절 → 닫힘.
 * 협력사 계정은 두지 않고, 본사 담당자가 연락을 받아 남긴다. 자체 공장은 {@link HqProductionService}의 [생산 시작]이 수락이다.
 * (예전에는 요청을 쓰자마자 배송이 시작돼, 받아들여지지 않은 요청과 오고 있는 물건이 구분되지 않았다)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HqSupplierReplyService {

    private final OrderRequestRepository orderRequestRepository;
    private final DeliveryService deliveryService;
    private final EntityManager entityManager;

    /** [협력사 수락] */
    @Transactional
    @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    public void accept(Long orderId, Long adminId) {
        OrderRequest order = lock(orderId);
        order.acceptBySupplier(LocalDateTime.now());
        deliveryService.startHqInbound(order);
        log.info("[입고 요청] #{} 협력사 수락, by={}", orderId, adminId);
    }

    /** [거절 · 취소] — 주문 중 수량에서도 빠진다 */
    @Transactional
    @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    public void decline(Long orderId, Long adminId, String reason) {
        lock(orderId).declineBySupplier("협력사 거절: " + reason.trim(), LocalDateTime.now());
        log.info("[입고 요청] #{} 협력사 거절로 닫음, by={}", orderId, adminId);
    }

    /** 잠근 뒤 최신 값을 다시 읽는다: 두 번 눌러도 한 번만 처리되게 */
    private OrderRequest lock(Long orderId) {
        OrderRequest order = orderRequestRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.ORDER_NOT_FOUND));
        entityManager.refresh(order, LockModeType.PESSIMISTIC_WRITE);
        return order;
    }
}
