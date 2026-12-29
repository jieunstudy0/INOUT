package com.jstudy.inout.stock.service;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.request.service.DeliveryIssueService;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.PendingReceipt;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.PendingReceiptLine;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.ReceiveLine;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.ReceiveRequest;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.ReceiveResponse;
import com.jstudy.inout.stock.entity.StoreStock;
import com.jstudy.inout.stock.entity.StoreStockChangeType;
import com.jstudy.inout.stock.entity.StoreStockHistory;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 배송 수령 확인 — 매장이 실제로 받은 수량만큼 매장 재고를 늘린다.
 *
 * 본사 재고는 이미 발주 승인 때 줄었으므로 여기서는 건드리지 않는다.
 * 덜 받은 수량은 발주 상세(receivedQuantity)와 이력 메모에 남겨, 나중에 수정 요청의 근거로 쓴다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class StoreReceiptService {

    /** 배송 완료 후 이 기간 안에만 수령 확인을 받는다 (기능 도입 전 오래된 배송 제외) */
    static final long RECEIPT_WINDOW_DAYS = Delivery.RECEIPT_WINDOW_DAYS;

    private final DeliveryRepository deliveryRepository;
    private final StoreStockRepository storeStockRepository;
    private final StoreStockHistoryRepository historyRepository;
    private final UserRepository userRepository;
    private final DeliveryIssueService deliveryIssueService;
    private final Notifier notifier;

    /**
     * 수령 확인할 배송: 처음 받는 배송, 그리고 본사가 부족분을 보충 발송한 배송.
     * 보충분은 보충 중인 품목만, 보충 수량을 "발주 수량" 자리에 담아 보여 준다 (resend = true).
     */
    public List<PendingReceipt> getPendingReceipts(Long userId) {
        Long storeId = StoreStockService.storeIdOf(loadUser(userId));
        return deliveryRepository.findPendingReceiptsByStore(storeId, windowStart()).stream()
                .map(d -> {
                    OrderRequest order = d.getOrderRequest();
                    boolean resend = d.isReceived() && d.isResendPending();
                    return PendingReceipt.builder()
                            .orderId(order.getId())
                            .deliveryStatus(d.getStatus().name())
                            .trackingNumber(d.getTrackingNumber())
                            .carrier(d.getCarrier())
                            .shippedAt(resend ? d.getResendShippedAt() : d.getShippedAt())
                            .deliveredAt(d.getDeliveredAt())
                            .expectedDate(resend ? null : d.getExpectedDate())
                            .requestUserName(order.getRequestUser().getName())
                            .resend(resend)
                            .lines(approvedDetails(order).stream()
                                    .filter(od -> !resend || od.resendPending() > 0)
                                    .map(od -> PendingReceiptLine.builder()
                                            .orderDetailId(od.getOrderDetailId())
                                            .itemId(od.getItem().getItemId())
                                            .itemName(od.getItem().getName())
                                            .imageUrl(od.getItem().getImageUrl())
                                            .unitDescription(od.getItem().getUnitDescription())
                                            .orderedQty(resend ? od.resendPending() : od.getRequestQuantity())
                                            .build())
                                    .toList())
                            .build();
                })
                .filter(r -> !r.getLines().isEmpty())
                .toList();
    }

    /** 수령 확인할 배송 한 건 (상세 화면) */
    public PendingReceipt getPendingReceipt(Long userId, Long orderId) {
        return getPendingReceipts(userId).stream().filter(r -> r.getOrderId().equals(orderId)).findFirst()
                .orElseThrow(() -> new InoutException(ErrorCode.DELIVERY_NOT_FOUND, "이미 수령 확인했거나 지금 수령 확인할 수 없는 배송입니다."));
    }

    /** 받은 수량만 반영하고, 덜 받은 품목이 있으면 본사에 알린다 (이상 신고를 함께 남기는 화면은 ReceiptIssueService를 쓴다) */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReceiveResponse receive(Long userId, Long orderId, ReceiveRequest request) {
        Received result = receiveQuietly(userId, orderId, request);
        notifyShortage(result.user(), result.order(), result.lines(), result.resend());
        return new ReceiveResponse(result.lines().size(), result.shortCount());
    }

    /**
     * 수령 확인을 반영한 결과.
     *
     * @param resend     보충분을 받은 것인지
     * @param lines      이번에 받은 품목 (상품 번호 순)
     * @param shortCount 덜 받은 품목 수
     */
    public record Received(User user, OrderRequest order, boolean resend, List<OrderDetail> lines, int shortCount) {
    }

    /**
     * 수령 확인. 모든 줄을 먼저 검사하고, 전부 통과했을 때만 매장 재고를 늘린다.
     * 배송 행을 잠가서 같은 배송을 두 번 수령 확인해도 한 번만 반영된다.
     * 잠금을 기다리는 동안 본사가 환불·파손 확인으로 바꾼 수량을 읽어야 해서 READ_COMMITTED로 둔다.
     * 본사에 알리는 것은 부르는 쪽이 한다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Received receiveQuietly(Long userId, Long orderId, ReceiveRequest request) {
        User user = loadUser(userId);
        Long storeId = StoreStockService.storeIdOf(user);

        Delivery delivery = deliveryRepository.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.DELIVERY_NOT_FOUND));
        OrderRequest order = delivery.getOrderRequest();
        User requester = order.getRequestUser();
        if (requester.getStore() == null || !storeId.equals(requester.getStore().getId())) {
            throw new InoutException(ErrorCode.CROSS_STORE_FORBIDDEN);
        }
        if (delivery.isReceived()) {
            // 이미 받은 배송은 본사가 보충 발송한 부족분이 있을 때만 다시 받는다
            if (!delivery.isResendPending()) {
                throw new InoutException(ErrorCode.ALREADY_RECEIVED);
            }
            return receiveResend(user, storeId, delivery, request);
        }
        if (delivery.getStatus() == DeliveryStatus.READY) {
            throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS, "아직 출발하지 않은 배송은 수령 확인할 수 없습니다.");
        }
        if (delivery.getStatus() == DeliveryStatus.COMPLETED
                && delivery.getDeliveredAt() != null && delivery.getDeliveredAt().isBefore(windowStart())) {
            throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS,
                    "배송 완료 후 " + RECEIPT_WINDOW_DAYS + "일이 지나 수령 확인할 수 없습니다. 점주 재고 조정으로 맞춰 주세요.");
        }
        return receiveFirst(user, user.getStore(), delivery, request, "수령");
    }

    /**
     * 매장이 수령 확인을 하지 않은 배송을 본사가 대신 받는다 (이상 신고를 처리하려고). 14일이 지났어도 된다.
     * 부르는 쪽(ReceiptIssueService)이 본사 권한과 신고를 확인하고 배송을 잠근 뒤 부른다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Received receiveForStore(User admin, Store store, Delivery delivery, ReceiveRequest request) {
        if (delivery.isReceived()) {
            throw new InoutException(ErrorCode.ALREADY_RECEIVED);
        }
        if (delivery.getStatus() == DeliveryStatus.READY) {
            throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS, "아직 출발하지 않은 배송은 수령 처리할 수 없습니다.");
        }
        return receiveFirst(admin, store, delivery, request, "본사 대신 수령");
    }

    /** 처음 받는 배송에 받은 수량을 적고 매장 재고를 늘린다. kind는 재고 이력 메모에 남는다 */
    private Received receiveFirst(User user, Store store, Delivery delivery, ReceiveRequest request, String kind) {
        Long storeId = store.getId();
        OrderRequest order = delivery.getOrderRequest();

        // 1) 검사: 승인된 품목마다 수령 수량이 하나씩 있어야 하고, 0 이상 발주 수량 이하여야 한다.
        Map<Long, OrderDetail> details = new HashMap<>();
        for (OrderDetail od : approvedDetails(order)) {
            details.put(od.getOrderDetailId(), od);
        }
        Map<Long, Integer> received = new HashMap<>();
        for (ReceiveLine line : request.getLines()) {
            OrderDetail od = details.get(line.getOrderDetailId());
            if (od == null || received.containsKey(line.getOrderDetailId())) {
                throw new InoutException(ErrorCode.INVALID_RECEIVED_QUANTITY, "이 배송에 없는 품목이 포함되어 있습니다.");
            }
            if (line.getReceivedQty() < 0 || line.getReceivedQty() > od.getRequestQuantity()) {
                throw new InoutException(ErrorCode.INVALID_RECEIVED_QUANTITY);
            }
            received.put(line.getOrderDetailId(), line.getReceivedQty());
        }
        if (received.size() != details.size()) {
            throw new InoutException(ErrorCode.INVALID_RECEIVED_QUANTITY, "모든 품목의 수령 수량을 입력해 주세요. (못 받은 품목은 0)");
        }

        // 2) 반영: 매장 재고 행을 itemId 오름차순으로 잠그고(없으면 만들고) 받은 만큼 늘린다.
        List<OrderDetail> ordered = details.values().stream()
                .sorted(Comparator.comparing(od -> od.getItem().getItemId()))
                .toList();
        int shortCount = 0;
        for (OrderDetail od : ordered) {
            int qty = received.get(od.getOrderDetailId());
            od.recordReceived(qty);
            if (qty < od.getRequestQuantity()) {
                shortCount++;
            }
            if (qty == 0) {
                continue;
            }
            StoreStock stock = storeStockRepository.findByStoreAndItemWithLock(storeId, od.getItem().getItemId())
                    .orElseGet(() -> storeStockRepository.save(StoreStock.create(store, od.getItem())));
            stock.increase(qty);
            String memo = qty < od.getRequestQuantity()
                    ? String.format("[%s 발주#%d] 발주 %d → 수령 %d (%d개 부족)", kind, order.getId(),
                            od.getRequestQuantity(), qty, od.getRequestQuantity() - qty)
                    : String.format("[%s 발주#%d] %d개", kind, order.getId(), qty);
            historyRepository.save(StoreStockHistory.builder()
                    .storeStock(stock).user(user).type(StoreStockChangeType.RECEIVE)
                    .changeQty(qty).memo(memo).build());
        }

        delivery.confirmReceipt(user, LocalDateTime.now());
        log.info("[매장 재고] {} 확인: orderId={}, storeId={}, 품목 {}개, 부족 {}개",
                kind, order.getId(), storeId, ordered.size(), shortCount);
        return new Received(user, order, false, ordered, shortCount);
    }

    /**
     * 보충분 수령 확인. 보충 중인 품목마다 받은 수량(0 ~ 보충 수량)을 받아, 받은 만큼 매장 재고를 늘리고
     * 발주 상세의 받은 수량에 더한다. 또 덜 왔으면 그만큼 다시 부족으로 남고 본사에 알린다.
     */
    private Received receiveResend(User user, Long storeId, Delivery delivery, ReceiveRequest request) {
        OrderRequest order = delivery.getOrderRequest();
        Map<Long, OrderDetail> pending = new HashMap<>();
        for (OrderDetail od : approvedDetails(order)) {
            if (od.resendPending() > 0) {
                pending.put(od.getOrderDetailId(), od);
            }
        }
        // 1) 검사: 보충 중인 품목마다 한 줄씩, 0 이상 보충 수량 이하
        Map<Long, Integer> received = new HashMap<>();
        for (ReceiveLine line : request.getLines()) {
            OrderDetail od = pending.get(line.getOrderDetailId());
            if (od == null || received.containsKey(line.getOrderDetailId())) {
                throw new InoutException(ErrorCode.INVALID_RECEIVED_QUANTITY, "이번 보충 배송에 없는 품목이 포함되어 있습니다.");
            }
            if (line.getReceivedQty() < 0 || line.getReceivedQty() > od.resendPending()) {
                throw new InoutException(ErrorCode.INVALID_RECEIVED_QUANTITY,
                        od.getItem().getName() + "의 받은 수량은 0개 이상, 보충 수량(" + od.resendPending() + "개) 이하로 입력해 주세요.");
            }
            received.put(line.getOrderDetailId(), line.getReceivedQty());
        }
        if (received.size() != pending.size()) {
            throw new InoutException(ErrorCode.INVALID_RECEIVED_QUANTITY, "보충 품목마다 받은 수량을 입력해 주세요. (못 받은 품목은 0)");
        }

        // 2) 반영: itemId 오름차순으로 매장 재고를 잠그고 받은 만큼 늘린다
        List<OrderDetail> ordered = pending.values().stream()
                .sorted(Comparator.comparing(od -> od.getItem().getItemId()))
                .toList();
        int shortCount = 0;
        for (OrderDetail od : ordered) {
            int sent = od.resendPending();
            int qty = received.get(od.getOrderDetailId());
            od.receiveResend(qty);
            if (qty < sent) {
                shortCount++;
            }
            if (qty == 0) {
                continue;
            }
            StoreStock stock = storeStockRepository.findByStoreAndItemWithLock(storeId, od.getItem().getItemId())
                    .orElseGet(() -> storeStockRepository.save(StoreStock.create(user.getStore(), od.getItem())));
            stock.increase(qty);
            String memo = qty < sent
                    ? String.format("[보충 수령 발주#%d] 보충 %d → 수령 %d (%d개 부족)", order.getId(), sent, qty, sent - qty)
                    : String.format("[보충 수령 발주#%d] %d개", order.getId(), qty);
            historyRepository.save(StoreStockHistory.builder()
                    .storeStock(stock).user(user).type(StoreStockChangeType.RECEIVE)
                    .changeQty(qty).memo(memo).build());
        }
        delivery.finishResend();
        deliveryIssueService.completeSettled(order.getId(), user);
        log.info("[매장 재고] 보충분 수령 확인: orderId={}, storeId={}, 품목 {}개, 또 부족 {}개",
                order.getId(), storeId, ordered.size(), shortCount);
        return new Received(user, order, true, ordered, shortCount);
    }

    /**
     * 덜 받은 품목이 있으면 본사에 알린다. 알림을 누르면 본사 [수령 확인]에서 그 발주가 펼쳐진다.
     * 매장이 신고를 따로 남기지 않아도 본사가 부족을 알 수 있게 한다.
     */
    public void notifyShortage(User user, OrderRequest order, List<OrderDetail> lines, boolean resend) {
        List<OrderDetail> shortLines = lines.stream().filter(od -> od.remainingShortage() > 0).toList();
        if (shortLines.isEmpty()) {
            return;
        }
        String storeName = user.getStore() != null ? user.getStore().getName() : "";
        String title = "[수량 부족] " + storeName + " 발주 #" + order.getId()
                + (resend ? " 보충분" : "") + " — " + shortLines.size() + "품목 덜 받음";
        String message = shortLines.stream()
                .map(od -> od.getItem().getName() + " " + od.remainingShortage() + "개 부족")
                .collect(Collectors.joining(", "));
        notifier.send(NotificationType.RECEIPT_SHORTAGE, title, message, user.getId(),
                Target.admins("/admin/receipts?orderId=" + order.getId()));
    }

    private static List<OrderDetail> approvedDetails(OrderRequest order) {
        return order.getOrderDetails().stream()
                .filter(od -> od.getStatus() == OrderDetailStatus.APPROVED)
                .toList();
    }

    private static LocalDateTime windowStart() {
        return LocalDateTime.now().minusDays(RECEIPT_WINDOW_DAYS);
    }

    private User loadUser(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
    }
}
