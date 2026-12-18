package com.jstudy.inout.order.service;

import com.jstudy.inout.payment.entity.DepositSource;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.config.CacheConfig;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.payment.dto.DepositDto;
import com.jstudy.inout.payment.service.DepositService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 점주가 이미 있는 매장 발주의 수량을 고치거나 취소한다.
 * - 결제 전 기안(REQUESTED): 돈이 오가지 않는다. 고쳐도 기안 그대로이고, 결제는 발주 상세에서 따로 한다.
 * - 결제한 발주(본사 승인 대기): 줄어든 만큼 예치금에 돌려주고, 늘어난 만큼 더 결제한다.
 * - 본사가 품목을 하나라도 승인·반려했으면 고칠 수 없다 (본사 재고와 환불이 이미 움직였다).
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrderChangeService {

    private final OrderRequestRepository orderRequestRepository;
    private final UserRepository userRepository;
    private final DepositService depositService;

    /** 품목 하나의 새 수량. 0이면 발주에서 뺀다 */
    public record LineQuantity(Long orderDetailId, int quantity) {
    }

    /** @param paid 결제한 발주였는지 @param difference 더 결제한 금액 (음수면 돌려준 금액) @param changedLines 수량이 바뀐 품목 수 */
    public record OrderChange(Long orderId, boolean paid, long difference, int changedLines) {
    }

    public static boolean isChangeable(OrderRequest order) {
        return !order.isHqPurchase()
                && (order.getStatus() == OrderStatus.REQUESTED || order.getStatus().isAwaitingHq())
                && !order.getOrderDetails().isEmpty()
                && order.getOrderDetails().stream().allMatch(d -> d.getStatus().canUpdate());
    }

    /** 수량 고치기. 모든 품목을 한 번씩 보내야 한다. 모두 검사한 뒤에만 바꾼다 */
    @Transactional
    @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    public OrderChange changeQuantities(Long ownerId, Long orderId, List<LineQuantity> lines) {
        OrderRequest order = lockChangeable(ownerId, orderId);
        Map<Long, Integer> next = checkLines(order, lines);
        int changed = (int) order.getOrderDetails().stream()
                .filter(d -> !next.get(d.getOrderDetailId()).equals(d.getRequestQuantity())).count();
        if (changed == 0) {
            throw new InoutException(ErrorCode.INVALID_ITEM_LINE, "바꾼 수량이 없습니다.");
        }
        long before = amountOf(order);
        long after = order.getOrderDetails().stream()
                .mapToLong(d -> d.getItemPriceSnapshot() * next.get(d.getOrderDetailId())).sum();
        boolean paid = order.getStatus().isAwaitingHq();
        if (paid) {
            settle(order, ownerId, after - before);
        }

        order.getOrderDetails().removeIf(d -> next.get(d.getOrderDetailId()) == 0);
        order.getOrderDetails().forEach(d -> d.updateQuantity(next.get(d.getOrderDetailId())));
        order.updateTotalPrice(after);
        log.info("[발주] 점주 수량 수정: orderId={}, {}원 → {}원, 결제한 발주={}, 바꾼 품목 {}개", orderId, before, after, paid, changed);
        return new OrderChange(orderId, paid, paid ? after - before : 0, changed);
    }

    /** 발주 취소. 결제한 발주면 전액을 매장 예치금에 돌려준다 */
    @Transactional
    @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    public OrderChange cancel(Long ownerId, Long orderId, String reason) {
        OrderRequest order = lockChangeable(ownerId, orderId);
        boolean paid = order.getStatus().isAwaitingHq();
        long refund = paid ? order.getTotalPrice() : 0;
        if (refund > 0) {
            refund(order, ownerId, refund, "발주 취소 환불 — 발주 #" + orderId, DepositSource.orderCancel(orderId));
        }
        order.updateStatus(OrderStatus.CANCELLED);
        order.updateRejectReason(reason);
        order.updateProcessDate(LocalDateTime.now());
        order.assignProcessUser(loadUser(ownerId));
        order.getOrderDetails().forEach(d -> d.decide(OrderDetailStatus.REJECTED, null));
        log.info("[발주] 점주 취소: orderId={}, 환불 {}원", orderId, refund);
        return new OrderChange(orderId, paid, -refund, order.getOrderDetails().size());
    }

    /** 본사 승인과 같은 행을 잠근다. 본사가 먼저 승인했으면 여기서 걸린다 */
    private OrderRequest lockChangeable(Long ownerId, Long orderId) {
        OrderRequest order = orderRequestRepository.findByIdForUpdateWithDetails(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.ORDER_NOT_FOUND));
        User owner = loadUser(ownerId);
        if (owner.getStore() == null || order.getRequestUser().getStore() == null
                || !Objects.equals(owner.getStore().getId(), order.getRequestUser().getStore().getId())) {
            throw new InoutException(ErrorCode.CROSS_STORE_FORBIDDEN, "소속 매장의 발주만 처리할 수 있습니다.");
        }
        if (!isChangeable(order)) {
            throw new InoutException(ErrorCode.INVALID_ORDER_STATUS, "본사가 처리했거나 끝난 발주라 고치거나 취소할 수 없습니다.");
        }
        return order;
    }

    private static Map<Long, Integer> checkLines(OrderRequest order, List<LineQuantity> lines) {
        Map<Long, Integer> next = lines.stream()
                .collect(Collectors.toMap(LineQuantity::orderDetailId, LineQuantity::quantity, (a, b) -> {
                    throw new InoutException(ErrorCode.INVALID_ITEM_LINE, "같은 품목이 두 번 들어 있습니다.");
                }));
        boolean sameItems = next.size() == order.getOrderDetails().size()
                && order.getOrderDetails().stream().allMatch(d -> next.containsKey(d.getOrderDetailId()));
        if (!sameItems) {
            throw new InoutException(ErrorCode.INVALID_ORDER_STATUS, "그사이 발주 품목이 바뀌었습니다. 다시 확인해 주세요.");
        }
        if (next.values().stream().anyMatch(q -> q < 0)) {
            throw new InoutException(ErrorCode.INVALID_ITEM_LINE);
        }
        if (next.values().stream().allMatch(q -> q == 0)) {
            throw new InoutException(ErrorCode.EMPTY_ORDER_ITEMS, "모든 품목을 빼려면 발주를 취소해 주세요.");
        }
        return next;
    }

    /** 늘어난 만큼은 처음 결제와 같은 규칙(1일 한도·잔액)으로 더 결제하고, 줄어든 만큼은 돌려준다 */
    private void settle(OrderRequest order, Long ownerId, long difference) {
        if (difference > 0) {
            Long payerId = order.getRequestUser().getId();
            User payer = userRepository.findByIdForUpdate(payerId)
                    .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
            try {
                payer.consumeDailyDeposit(difference);
            } catch (IllegalStateException e) {
                throw new InoutException(ErrorCode.DAILY_DEPOSIT_LIMIT_EXCEEDED);
            }
            depositService.deductDeposit(payerId, ownerId, difference, "발주 수량 변경 추가 결제 — 발주 #" + order.getId(), DepositSource.orderChange(order.getId()));
        } else if (difference < 0) {
            refund(order, ownerId, -difference, "발주 수량 변경 환불 — 발주 #" + order.getId(), DepositSource.orderChange(order.getId()));
        }
    }

    private void refund(OrderRequest order, Long ownerId, long amount, String description, DepositSource source) {
        depositService.refundDeposit(order.getRequestUser().getId(), ownerId,
                DepositDto.RefundRequest.builder().amount(amount).description(description).build(), source);
    }

    private static long amountOf(OrderRequest order) {
        return order.getOrderDetails().stream().mapToLong(d -> d.getItemPriceSnapshot() * d.getRequestQuantity()).sum();
    }

    private User loadUser(Long userId) {
        return userRepository.findById(userId).orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
    }
}
