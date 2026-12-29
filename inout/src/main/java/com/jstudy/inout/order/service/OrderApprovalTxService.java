package com.jstudy.inout.order.service;

import com.jstudy.inout.payment.entity.DepositSource;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import com.jstudy.inout.common.config.CacheConfig;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.event.OrderStateChangedEvent;
import com.jstudy.inout.delivery.service.DeliveryService;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.payment.service.DepositService;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.StockUsageHistory;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockUsageHistoryRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.jstudy.inout.payment.dto.DepositDto;
import com.jstudy.inout.stock.exception.NotEnoughStockException;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderApprovalTxService {

    private final OrderRequestRepository orderRequestRepository;
    private final StockUsageHistoryRepository usageHistoryRepository;
    private final ItemRepository itemRepository;
    private final UserRepository userRepository;
    private final DeliveryService deliveryService;
    private final DepositService depositService;
    private final EntityManager entityManager;
    private final ApplicationEventPublisher eventPublisher;


    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.STOCK_ALERTS, allEntries = true),
            @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    })
    public boolean processSingleOrderApproval(Long orderId, Long adminId, String seenKey) {
        OrderRequest order = orderRequestRepository.findByIdForUpdateWithDetails(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.ORDER_NOT_FOUND));
        User adminUser = userRepository.findById(adminId)
                .orElseThrow(() -> new InoutException(ErrorCode.ADMIN_NOT_FOUND));
        boolean aiSuggestedOrder = order.isHqPurchase();

        // 잠금을 잡은 뒤에 상태를 다시 확인한다. 일괄 승인은 앞에서 상태를 보지 않고,
        // 단건 승인도 잠금 전에 본 상태라 그사이 반려·취소됐을 수 있다.
        // (반려·환불된 발주가 일괄 승인으로 다시 '승인'되고 배송까지 만들어지던 문제)
        boolean aiDraft = aiSuggestedOrder && order.getStatus() == OrderStatus.REQUESTED;
        if (!(order.getStatus().isAwaitingHq() || aiDraft)) {
            throw new InoutException(ErrorCode.INVALID_ORDER_STATUS, "본사 승인 대기 상태의 발주만 승인할 수 있습니다.");
        }
        order.requireSameQuantities(seenKey);   // 재고를 보기 전에 검사한다. 본 적 없는 수량 때문에 자동 반려되지 않게

        List<OrderDetail> waitingDetails = order.getOrderDetails().stream()
                .filter(detail -> detail.getStatus().isWaiting())
                // 상품을 늘 같은 순서로 잠근다. 발주마다 담긴 순서대로 잠그면 동시에 승인할 때 서로를 기다린다 (교착 상태)
                .sorted(Comparator.comparing(detail -> detail.getItem().getItemId()))
                .toList();

        // 한꺼번에 승인·반려하는 이 경로는 "모든 품목이 아직 대기 중"일 때만 맞다.
        // 재고 부족이면 발주 전체 금액을 돌려주는데, 이미 품목별로 반려·환불된 품목이 있으면 그 금액이 두 번 나간다.
        // 품목별 처리가 시작된 발주는 품목별 처리(processOrderItems)로 마무리한다.
        if (!aiSuggestedOrder) {
            requireAllWaiting(order, waitingDetails);
        }

        if (aiSuggestedOrder) {
            order.prepareHqPurchaseSnapshot();
            for (OrderDetail detail : waitingDetails) {
                detail.updateStatus(OrderDetailStatus.APPROVED);
            }
            order.updateStatus(OrderStatus.APPROVED);
            order.updateProcessDate(LocalDateTime.now());
            deliveryService.startHqInbound(order);
            publishOrderStateChanged(order);
            return true;
        }

        try {
            Map<Long, Item> lockedItems = new LinkedHashMap<>();
            for (OrderDetail detail : waitingDetails) {
                Long itemId = detail.getItem().getItemId();
                Item item = lockedItems.computeIfAbsent(itemId, id ->
                        itemRepository.findByIdWithLock(id)
                                .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND)));
                
                entityManager.refresh(item, LockModeType.PESSIMISTIC_WRITE);

                if (item.getCurrentStock() < detail.getRequestQuantity()) {
                    throw NotEnoughStockException.withCurrentStock(
                            item.getCurrentStock(), detail.getRequestQuantity());
                }
            }

            for (OrderDetail detail : waitingDetails) {
                Item item = lockedItems.get(detail.getItem().getItemId());
                item.removeStock(detail.getRequestQuantity());

                StockUsageHistory usage = StockUsageHistory.builder()
                        .item(item)
                        .user(adminUser)
                        .usageQuantity(detail.getRequestQuantity())
                        .resultStock(item.getCurrentStock())
                        .memo("발주 승인 (주문번호: " + orderId + ")")
                        .build();
                usageHistoryRepository.save(usage);

                detail.recordShipment(item.stockUnitCost(), LocalDateTime.now());
                detail.updateStatus(OrderDetailStatus.APPROVED);
            }

            order.updateStatus(OrderStatus.APPROVED);
            order.updateProcessDate(LocalDateTime.now());
            deliveryService.createDeliveryIfAbsentForCompletedOrder(order);
            publishOrderStateChanged(order);
            return true;

        } catch (NotEnoughStockException e) {
            depositService.refundDeposit(
                    order.getRequestUser().getId(), 
                    adminId,                        
                    DepositDto.RefundRequest.builder()
                            .amount(order.getTotalPrice())
                            .description("재고 부족으로 인한 시스템 자동 취소 및 환불 (발주 #" + order.getId() + ")")
                            .build(),
                    DepositSource.orderStockShort(order.getId())
            );

            order.updateStatus(OrderStatus.REJECTED);
            order.updateRejectReason("재고 부족 자동 취소: " + e.getMessage());
            order.updateProcessDate(LocalDateTime.now());

            for (OrderDetail detail : waitingDetails) {
                detail.updateStatus(OrderDetailStatus.REJECTED);
            }

            publishOrderStateChanged(order);
            return false;
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    public void processSingleOrderRejection(Long orderId, Long adminId, String reason, String seenKey) {
        OrderRequest order = orderRequestRepository.findByIdForUpdateWithDetails(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.ORDER_NOT_FOUND));

        // 잠근 뒤에 상태를 다시 본다. 그사이 다른 관리자가 승인했거나 점주가 취소했으면 환불 없이 '반려'로만 덮어쓰게 된다
        if (!order.getStatus().isAwaitingHq()) {
            throw new InoutException(ErrorCode.INVALID_ORDER_STATUS, "본사 승인 대기 상태의 발주만 반려할 수 있습니다.");
        }
        order.requireSameQuantities(seenKey);
        // 전액 환불은 품목별 처리(부분 환불·차감)가 하나도 없을 때만 맞다. 대기로 둔 품목은 돈·재고가 그대로라 괜찮다
        requireAllWaiting(order, order.getOrderDetails().stream()
                .filter(detail -> detail.getStatus().canUpdate())
                .toList());
        depositService.refundDeposit(
                order.getRequestUser().getId(),
                adminId,                   
                DepositDto.RefundRequest.builder()
                        .amount(order.getTotalPrice())
                        .description("관리자 전체 반려로 인한 예치금 환불 (주문번호: #" + orderId + ")")
                        .build(),
                DepositSource.orderReject(orderId)
        );

        order.updateStatus(OrderStatus.REJECTED);
        order.updateRejectReason(reason);
        order.updateProcessDate(LocalDateTime.now());

        for (OrderDetail detail : order.getOrderDetails()) {
            detail.decide(OrderDetailStatus.REJECTED, null);   // 사유는 발주에 남긴다. 대기로 두며 적은 사유는 지운다
        }

        publishOrderStateChanged(order);
    }

    private static void requireAllWaiting(OrderRequest order, List<OrderDetail> waitingDetails) {
        if (waitingDetails.size() != order.getOrderDetails().size()) {
            throw new InoutException(ErrorCode.INVALID_ORDER_STATUS,
                    "품목별 처리가 시작된 발주입니다. 남은 품목은 발주 상세에서 품목별로 처리해 주세요.");
        }
    }

    private void publishOrderStateChanged(OrderRequest order) {
        // 본사가 발주 상태를 바꾸는 길은 모두 여기를 지난다 (승인·반려·재고 부족 자동 반려·품목별 처리)
        log.info("[발주] 본사 처리: orderId={}, 상태={}, {}원", order.getId(), order.getStatus(), order.getTotalPrice());
        eventPublisher.publishEvent(new OrderStateChangedEvent(order.getId()));
    }


}