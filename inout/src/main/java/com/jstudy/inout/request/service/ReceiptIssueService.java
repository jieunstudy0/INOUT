package com.jstudy.inout.request.service;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.request.dto.ChangeRequestDtos.EarlyReport;
import com.jstudy.inout.request.dto.ChangeRequestDtos.EarlyWrongItem;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ItemQuantity;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ReceiptDetail;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ReceiptForm;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ReceiptLine;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ReceiptResult;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.entity.DeliveryIssueType;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.PendingReceipt;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.ReceiveLine;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.ReceiveRequest;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.service.StoreReceiptService;
import com.jstudy.inout.stock.service.StoreReceiptService.Received;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * 수령 확인과 배송 이상 신고를 한 번에 처리한다.
 *
 * 본사는 받은 수량이 정해져야 신고를 처리할 수 있다. 신고만 먼저 받으면 처리할 길이 없어서,
 * 매장이 품목마다 정상·파손 수량을 적으면 수령 확인과 신고를 같은 트랜잭션에 남긴다.
 * <ul>
 *   <li>정상 수량만 매장 재고에 들어간다. 파손된 수량은 들어가지 않으므로 본사가 확인할 때 매장 재고를 또 빼지 않는다.</li>
 *   <li>덜 온 수량은 수량 부족 신고, 잘못 온 상품이 있으면 오배송 신고에 함께 적는다. 파손은 따로 신고한다.</li>
 *   <li>수령 확인이 빠진 채 들어온 신고는 본사가 매장에 확인을 요청하거나 대신 수령 처리한다.</li>
 * </ul>
 * 한 발주의 수령·신고 처리는 모두 배송을 먼저 잠가 차례로 지나간다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReceiptIssueService {

    private static final String ASKED = "매장에 수령 확인을 요청했습니다";
    /** change_request.content 길이 */
    private static final int MAX_CONTENT = 1000;

    private final StoreReceiptService storeReceiptService;
    private final ChangeRequestService changeRequestService;
    private final ChangeRequestRepository requestRepository;
    private final DeliveryRepository deliveryRepository;
    private final UserRepository userRepository;
    private final ChangeRequestNotices notices;
    private final EntityManager entityManager;

    // ── 매장 ─────────────────────────────────────────────────────────

    public ReceiptDetail getReceipt(Long userId, Long orderId) {
        PendingReceipt receipt = storeReceiptService.getPendingReceipt(userId, orderId);
        if (receipt.isResend()) {
            return new ReceiptDetail(receipt, List.of());
        }
        return new ReceiptDetail(receipt, requestRepository.findAllById(requestRepository.findOpenStockIssueIds(orderId)).stream()
                .filter(r -> !r.isConfirmed())
                .map(r -> new EarlyReport(r.getId(), r.getIssueType(), r.getIssueType().getLabel(), r.getContent(), r.getPhotoUrl(),
                        r.getItems().stream().map(i -> new ItemQuantity(i.getOrderDetail().getOrderDetailId(), i.getQuantity())).toList(),
                        r.getWrongItems().stream().map(w -> new EarlyWrongItem(w.getItem().getItemId(), w.getItem().getName(), w.getQuantity())).toList()))
                .toList());
    }

    /** 정상 수량을 매장 재고에 넣고, 덜 온 것·파손·잘못 온 상품은 이상 신고로 남긴다. 하나라도 틀리면 모두 되돌린다 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReceiptResult receive(Long userId, ActorRole role, Long orderId, ReceiptForm form, MultipartFile photo) {
        // 보충분은 받고 나면 보낸 수량이 지워지므로, 배송을 잠근 채로 먼저 적어 둔다 (권한·상태·품목은 receiveQuietly가 검사한다)
        Delivery delivery = deliveryRepository.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.DELIVERY_NOT_FOUND));
        boolean resend = delivery.isReceived();
        Map<Long, Integer> sent = delivery.getOrderRequest().getOrderDetails().stream()
                .collect(Collectors.toMap(OrderDetail::getOrderDetailId, od -> resend ? od.resendPending() : od.getRequestQuantity()));
        if (form.lines().stream().anyMatch(l -> sent.containsKey(l.orderDetailId())
                && l.damagedQty() > sent.get(l.orderDetailId()) - l.goodQty())) {
            throw new InoutException(ErrorCode.INVALID_RECEIVED_QUANTITY, "정상과 파손을 더한 수량은 보낸 수량 이하여야 합니다.");
        }
        Map<Item, Integer> wrongItems = changeRequestService.wrongItemsOf(form.wrongItems());

        Received received = storeReceiptService.receiveQuietly(userId, orderId, new ReceiveRequest(form.lines().stream()
                .map(l -> new ReceiveLine(l.orderDetailId(), l.goodQty())).toList()));

        Map<Long, ReceiptLine> lines = form.lines().stream().collect(Collectors.toMap(ReceiptLine::orderDetailId, l -> l));
        Map<OrderDetail, Integer> damaged = new LinkedHashMap<>();
        Map<OrderDetail, Integer> missing = new LinkedHashMap<>();
        for (OrderDetail od : received.lines()) {
            ReceiptLine line = lines.get(od.getOrderDetailId());
            if (line.damagedQty() > 0) {
                damaged.put(od, line.damagedQty());
            }
            int rest = sent.get(od.getOrderDetailId()) - line.goodQty() - line.damagedQty();
            if (rest > 0) {
                missing.put(od, rest);
            }
        }

        List<ChangeRequest> open = openReports(orderId);
        if (resend) {
            // 아직 열려 있는 신고의 품목이 또 덜 왔으면 그 신고에서 이어서 처리한다. 같은 부족을 새로 신고하지 않고 알림만 보낸다
            List<OrderDetail> already = missing.keySet().stream().filter(od -> open.stream().flatMap(r -> r.getItems().stream())
                    .anyMatch(i -> i.getOrderDetail().getOrderDetailId().equals(od.getOrderDetailId()))).toList();
            already.forEach(missing::remove);
            storeReceiptService.notifyShortage(received.user(), received.order(), already, true);
        }

        List<Report> reports = new ArrayList<>();
        if (!wrongItems.isEmpty()) {
            reports.add(new Report(DeliveryIssueType.WRONG_ITEM, missing, wrongItems));
        } else if (!missing.isEmpty()) {
            reports.add(new Report(DeliveryIssueType.SHORTAGE, missing, Map.of()));
        }
        if (!damaged.isEmpty()) {
            reports.add(new Report(DeliveryIssueType.DAMAGED, damaged, Map.of()));
        }
        String photoUrl = reports.isEmpty() ? null : changeRequestService.uploadPhoto(photo);
        List<ChangeRequest> early = resend ? List.of() : open.stream().filter(r -> !r.isConfirmed()).toList();
        List<Long> ids = new ArrayList<>();
        for (Report report : reports) {
            ids.add(save(received, role, report, form.memo(), photoUrl, early));
        }
        // 먼저 보낸 신고인데 이번에 적지 않은 종류는 그대로 두고, 이제 처리할 수 있다고 본사에 알린다
        early.stream().filter(r -> !ids.contains(r.getId())).forEach(r -> {
            r.addLog(received.user(), "수령 확인을 했습니다 (이 신고의 문제는 다시 적지 않았습니다)");
            notifyReceived(r, userId);
        });
        log.info("[수령 확인] 함께 남긴 이상 신고: orderId={}, requestIds={}, by={}", orderId, ids, userId);
        return new ReceiptResult(received.lines().size(), ids);
    }

    private record Report(DeliveryIssueType type, Map<OrderDetail, Integer> items, Map<Item, Integer> wrongItems) {
    }

    /** 수령 확인 전에 같은 종류로 보낸 신고가 있으면 그 신고의 수량을 고치고(같은 문제를 두 번 처리하지 않게), 없으면 새로 남긴다 */
    private Long save(Received received, ActorRole role, Report report, String memo, String photoUrl, List<ChangeRequest> early) {
        String text = summaryOf(report) + (memo == null || memo.isBlank() ? "" : "\n\n" + memo.trim());
        Optional<ChangeRequest> same = early.stream().filter(r -> r.getIssueType() == report.type()).findFirst();
        if (same.isEmpty()) {
            return changeRequestService.createFromReceipt(received.user(), role, received.order(), report.type(), report.items(),
                    report.wrongItems(), text.length() > MAX_CONTENT ? text.substring(0, MAX_CONTENT - 1) + "…" : text, photoUrl);
        }
        ChangeRequest r = same.get();
        r.rewriteReport(report.items(), report.wrongItems(), photoUrl);
        r.addLog(received.user(), "수령 확인하면서 수량을 다시 적었습니다: " + text);
        notifyReceived(r, received.user().getId());
        return r.getId();
    }

    private void notifyReceived(ChangeRequest r, Long userId) {
        notices.toHandler(NotificationType.CHANGE_REQUEST_UPDATED, r,
                "[" + r.getIssueType().getLabel() + "] " + r.getStore().getName() + "에서 수령 확인을 했습니다", userId);
    }

    private static String summaryOf(Report report) {
        String problem = report.type() == DeliveryIssueType.DAMAGED ? "파손" : "덜 옴";
        return Stream.concat(
                report.wrongItems().entrySet().stream().map(e -> "잘못 온 상품 " + e.getKey().getName() + " " + e.getValue() + "개"),
                report.items().entrySet().stream().map(e -> e.getKey().getItem().getName() + " " + e.getValue() + "개 " + problem))
                .collect(Collectors.joining(", "));
    }

    /** 아직 끝나지 않은 그 발주의 신고. 번호로 하나씩 잠근다 (배송을 잠근 채로 부른다) */
    private List<ChangeRequest> openReports(Long orderId) {
        return requestRepository.findOpenStockIssueIds(orderId).stream()
                .flatMap(id -> requestRepository.findByIdWithLock(id).stream())
                .filter(r -> !r.getStatus().isFinished()).toList();
    }

    // ── 본사 ─────────────────────────────────────────────────────────

    /** 매장에 수령 확인을 해 달라고 알린다. 하루에 한 번만 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void askReceipt(Long adminId, ActorRole role, Long requestId) {
        Waiting w = lockWaiting(adminId, role, requestId);
        if (!w.delivery().awaitsStoreReceipt(LocalDateTime.now())) {
            throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS, "지금은 매장이 수령 확인할 수 없는 배송입니다.");
        }
        ChangeRequest r = w.request();
        if (r.getLogs().stream().anyMatch(l -> l.getMessage().equals(ASKED) && l.getCreatedAt().toLocalDate().equals(LocalDate.now()))) {
            throw new InoutException(ErrorCode.INVALID_REQUEST_STATUS, "오늘 이미 요청했습니다. 급하면 매장에 전화로 물어보고 대신 수령 처리해 주세요.");
        }
        r.addLog(w.admin(), ASKED);
        notices.askReceipt(r, adminId);
        log.info("[배송 이상] 수령 확인 요청: requestId={}, orderId={}, by={}", requestId, r.getRefId(), adminId);
    }

    /** 매장 대신 받은 수량을 적는다. 그만큼 매장 재고가 늘고, 이어서 신고를 처리할 수 있다 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void receiveForStore(Long adminId, ActorRole role, Long requestId, List<ItemQuantity> lines) {
        Waiting w = lockWaiting(adminId, role, requestId);
        ChangeRequest r = w.request();
        Received received = storeReceiptService.receiveForStore(w.admin(), r.getStore(), w.delivery(), new ReceiveRequest(lines.stream()
                .map(l -> new ReceiveLine(l.orderDetailId(), l.quantity())).toList()));
        String summary = received.lines().stream().map(od -> od.getItem().getName() + " " + od.getReceivedQuantity() + "개")
                .collect(Collectors.joining(", "));
        r.addLog(w.admin(), "매장 대신 수령 처리했습니다: " + summary);
        notices.toStore(r, "본사가 발주 #" + r.getRefId() + "을 대신 수령 처리했습니다", "매장 재고에 들어간 수량: " + summary, adminId);
        log.info("[배송 이상] 본사 대신 수령: requestId={}, orderId={}, by={}", requestId, r.getRefId(), adminId);
    }

    /** 수령 확인을 기다리는 신고 */
    private record Waiting(ChangeRequest request, Delivery delivery, User admin) {
    }

    private Waiting lockWaiting(Long adminId, ActorRole role, Long requestId) {
        if (role != ActorRole.ADMIN) {
            throw new InoutException(ErrorCode.FORBIDDEN);
        }
        ChangeRequest r = requestRepository.findById(requestId)
                .orElseThrow(() -> new InoutException(ErrorCode.CHANGE_REQUEST_NOT_FOUND));
        if (!r.isStockIssue()) {
            throw new InoutException(ErrorCode.INVALID_REQUEST_STATUS, "발주의 수량 부족·파손·오배송 신고에서만 할 수 있습니다.");
        }
        Delivery delivery = deliveryRepository.findByOrderIdForUpdate(r.getRefId())
                .orElseThrow(() -> new InoutException(ErrorCode.DELIVERY_NOT_FOUND));
        // 잠금을 기다리는 동안 다른 사람이 처리했을 수 있어 최신 값으로 다시 읽는다
        entityManager.refresh(r, LockModeType.PESSIMISTIC_WRITE);
        if (r.getStatus().isFinished()) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED, "이미 처리가 끝난 요청입니다.");
        }
        if (delivery.isReceived()) {
            throw new InoutException(ErrorCode.ALREADY_RECEIVED);
        }
        User admin = userRepository.findById(adminId).orElseThrow(() -> new InoutException(ErrorCode.ADMIN_NOT_FOUND));
        return new Waiting(r, delivery, admin);
    }
}
