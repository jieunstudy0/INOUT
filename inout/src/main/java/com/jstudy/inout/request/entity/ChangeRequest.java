package com.jstudy.inout.request.entity;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.entity.BaseTimeEntity;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.stock.entity.Item;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 현장 수정 요청. 현장에서 문제를 발견한 사람이 그 자리에서 남기고, 권한 있는 사람이 처리한다.
 *
 * 요청을 보내는 것만으로는 데이터가 바뀌지 않는다.
 * - 발주의 수량 부족·파손·오배송 신고: 본사가 수량을 확인하고 다시 보내기·환불·돌려받기를 하면 재고·예치금이 함께 바뀐다 (DeliveryIssueService)
 * - 매장 재고 정정, 발주 수정·취소, 연차 변경·취소, 내 정보 수정: 점주가 요청 상세에서 고치면 요청도 함께 완료된다 (OwnerResolveService)
 * - 그 밖의 요청: 처리하는 사람이 알맞은 화면에서 고친 뒤 이 요청을 완료로 바꾼다
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "change_request", indexes = {
        @Index(name = "idx_change_request_store_status", columnList = "store_id, status"),
        @Index(name = "idx_change_request_requester", columnList = "requester_id")
})
public class ChangeRequest extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "request_id")
    private Long id;

    @Version
    private Long version;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_id", nullable = false)
    private Store store;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requester_id", nullable = false)
    private User requester;

    /** 요청한 사람이 점주였는지 (결과 알림을 어느 화면으로 보낼지 정한다) */
    @Column(name = "requested_by_owner", nullable = false)
    private boolean requestedByOwner;

    /** 종류가 늘어날 때 MySQL ENUM 칼럼이면 새 값이 저장되지 않아 VARCHAR로 둔다 (ChangeRequestColumnRunner가 예전 칼럼을 넓힌다) */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 30)
    private ChangeRequestCategory category;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ChangeRequestCategory.Handler handler;

    /** 요청 금액 (예치금 충전 요청에만 있다) */
    @Column(name = "amount")
    private Long amount;

    /** 배송 이상의 세부 종류 (배송 이상 요청에만 있다) */
    @Enumerated(EnumType.STRING)
    @Column(name = "issue_type", length = 20)
    private DeliveryIssueType issueType;

    @Enumerated(EnumType.STRING)
    @Column(name = "ref_type", nullable = false, length = 20)
    private ChangeRequestRefType refType;

    @Column(name = "ref_id")
    private Long refId;

    /** 대상 이름 스냅샷 (예: "발주 #12", "원두 1kg") */
    @Column(name = "ref_label", length = 100)
    private String refLabel;

    @Column(nullable = false, length = 100)
    private String title;

    @Column(nullable = false, length = 1000)
    private String content;

    @Column(name = "photo_url", length = 255)
    private String photoUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ChangeRequestStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "handled_by")
    private User handledBy;

    private LocalDateTime handledAt;

    /** 처리한 사람이 남긴 답변 (반려 사유 포함) */
    @Column(name = "response_message", length = 255)
    private String responseMessage;

    /** 덜 왔거나 파손된 품목 (발주의 수량 부족·파손·오배송 신고에만 있다) */
    @OneToMany(mappedBy = "request", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<ChangeRequestItem> items = new ArrayList<>();

    /** 잘못 온 상품 (발주의 오배송 신고에만 있다) */
    @OneToMany(mappedBy = "request", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<ChangeRequestWrongItem> wrongItems = new ArrayList<>();

    /** 매장이 잘못 온 상품을 본사로 보낸 때와 보낸 방법(택배사·송장번호 등) */
    @Column(name = "return_sent_at")
    private LocalDateTime returnSentAt;

    @Column(name = "return_note", length = 100)
    private String returnNote;

    /** 처리하며 한 일 */
    @OneToMany(mappedBy = "request", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<ChangeRequestLog> logs = new ArrayList<>();

    @Builder
    private ChangeRequest(Store store, User requester, boolean requestedByOwner, ChangeRequestCategory category,
                          DeliveryIssueType issueType, Long amount, ChangeRequestRefType refType, Long refId, String refLabel,
                          String title, String content, String photoUrl) {
        this.store = store;
        this.requester = requester;
        this.requestedByOwner = requestedByOwner;
        this.category = category;
        this.handler = category.getHandler();
        // 세부 종류는 배송 이상에만 둔다. 고르지 않고 보낸 배송 이상은 '기타'로 받는다.
        if (category == ChangeRequestCategory.DELIVERY_ISSUE) {
            this.issueType = issueType == null ? DeliveryIssueType.OTHER : issueType;
        }
        // 금액은 예치금 충전 요청에만 둔다 (검사는 서비스에서 한다)
        if (category == ChangeRequestCategory.DEPOSIT_CHARGE) {
            this.amount = amount;
        }
        this.refType = refType == null ? ChangeRequestRefType.NONE : refType;
        this.refId = refId;
        this.refLabel = refLabel;
        this.title = title;
        this.content = content;
        this.photoUrl = photoUrl;
        this.status = ChangeRequestStatus.REQUESTED;
    }

    /**
     * 상태 변경. 끝난 요청(완료·반려)은 다시 바꿀 수 없고, 접수 상태로 되돌릴 수도 없다.
     * 반려할 때는 사유가 필요하다.
     */
    public void changeStatus(User handler, ChangeRequestStatus next, String message) {
        if (status.isFinished()) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED, "이미 처리가 끝난 요청입니다.");
        }
        // 취소는 요청한 본인만 cancelByRequester로 한다 (처리하는 쪽이 고를 수 없음)
        if (next == ChangeRequestStatus.REQUESTED || next == ChangeRequestStatus.CANCELLED || next == status) {
            throw new InoutException(ErrorCode.INVALID_REQUEST_STATUS);
        }
        if (next == ChangeRequestStatus.REJECTED && isConfirmed()) {
            throw new InoutException(ErrorCode.INVALID_REQUEST_STATUS,
                    "수량을 확인해 재고에 반영한 신고는 반려할 수 없습니다. 다시 보내거나 환불해 주세요.");
        }
        if (next == ChangeRequestStatus.DONE && isStockIssue() && !isSettled()) {
            throw new InoutException(ErrorCode.INVALID_REQUEST_STATUS, isConfirmed()
                    ? "아직 처리하지 않은 품목이 있어 완료할 수 없습니다. 모두 처리하면 저절로 완료됩니다."
                    : "수량을 확인하지 않은 신고는 완료할 수 없습니다. 문제가 없는 신고면 사유를 적어 반려해 주세요.");
        }
        if (next == ChangeRequestStatus.REJECTED && (message == null || message.isBlank())) {
            throw new InoutException(ErrorCode.REJECT_REASON_REQUIRED);
        }
        this.status = next;
        this.handledBy = handler;
        this.handledAt = LocalDateTime.now();
        if (message != null && !message.isBlank()) {
            this.responseMessage = message.trim();
        }
        addLog(handler, "상태를 '" + next.getLabel() + "'로 바꿨습니다" + (message == null || message.isBlank() ? "" : ": " + message.trim()));
    }

    // ── 발주의 수량 부족·파손·오배송 신고 ───────────────────────────────────────

    /** 품목과 수량으로 처리하는 신고인지: 발주를 가리키는 수량 부족·파손·오배송 */
    public boolean isStockIssue() {
        return refType == ChangeRequestRefType.ORDER && issueType != null && issueType.changesStock();
    }

    public void addItem(OrderDetail orderDetail, int quantity) {
        items.add(new ChangeRequestItem(this, orderDetail, quantity));
    }

    public void addWrongItem(Item item, int quantity) {
        wrongItems.add(new ChangeRequestWrongItem(this, item, quantity));
    }

    /**
     * 수령 확인하면서 신고를 다시 적는다 (본사가 확인하기 전에만). 사진은 새로 올렸을 때만 바꾼다.
     * 모두 지우고 새로 넣으면 유니크 키(신고·품목)에 걸려서, 있는 줄은 수량만 고친다.
     */
    public void rewriteReport(Map<OrderDetail, Integer> newItems, Map<Item, Integer> newWrongItems, String newPhotoUrl) {
        items.removeIf(i -> newItems.keySet().stream().noneMatch(od -> sameDetail(i, od)));
        newItems.forEach((od, qty) -> items.stream().filter(i -> sameDetail(i, od)).findFirst()
                .ifPresentOrElse(i -> i.changeQuantity(qty), () -> addItem(od, qty)));
        wrongItems.removeIf(w -> newWrongItems.keySet().stream().noneMatch(item -> sameItem(w, item)));
        newWrongItems.forEach((item, qty) -> wrongItems.stream().filter(w -> sameItem(w, item)).findFirst()
                .ifPresentOrElse(w -> w.changeQuantity(qty), () -> addWrongItem(item, qty)));
        if (newPhotoUrl != null) {
            this.photoUrl = newPhotoUrl;
        }
    }

    private static boolean sameDetail(ChangeRequestItem line, OrderDetail od) {
        return line.getOrderDetail().getOrderDetailId().equals(od.getOrderDetailId());
    }

    private static boolean sameItem(ChangeRequestWrongItem line, Item item) {
        return line.getItem().getItemId().equals(item.getItemId());
    }

    /** 본사가 수량을 확인해 재고에 반영했는지 */
    public boolean isConfirmed() {
        return items.stream().anyMatch(i -> i.getConfirmedQuantity() != null)
                || wrongItems.stream().anyMatch(w -> w.getConfirmedQuantity() != null);
    }

    /** 본사가 확인한 수량을 적는다. 신고에 없던 품목이면 줄을 더한다. 검사는 서비스가 먼저 한다 */
    public void confirmItem(OrderDetail orderDetail, int quantity, IssueStoreStock storeStock, boolean backToHq) {
        ChangeRequestItem item = items.stream()
                .filter(i -> i.getOrderDetail().getOrderDetailId().equals(orderDetail.getOrderDetailId()))
                .findFirst().orElse(null);
        if (item == null) {
            item = new ChangeRequestItem(this, orderDetail, 0);
            items.add(item);
        }
        item.confirm(quantity, storeStock, backToHq);
    }

    /** 본사가 확인한 잘못 간 수량을 적는다. 신고에 없던 상품이면 줄을 더한다 */
    public void confirmWrongItem(Item item, int quantity) {
        ChangeRequestWrongItem line = wrongItems.stream()
                .filter(w -> w.getItem().getItemId().equals(item.getItemId())).findFirst().orElse(null);
        if (line == null) {
            line = new ChangeRequestWrongItem(this, item, 0);
            wrongItems.add(line);
        }
        line.confirm(quantity);
    }

    /** 매장이 잘못 온 상품을 본사로 보냈다. 본사가 받아 정리하기 전에 한 번만 */
    public void sendReturn(User sender, String note) {
        if (returnSentAt != null) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED, "이미 본사로 보냈다고 알린 신고입니다.");
        }
        if (!isWaitingReturn()) {
            throw new InoutException(ErrorCode.INVALID_REQUEST_STATUS, "지금은 본사로 돌려보낼 상품이 없습니다.");
        }
        this.returnSentAt = LocalDateTime.now();
        this.returnNote = note == null || note.isBlank() ? null : note.trim();
        addLog(sender, "잘못 온 상품을 본사로 보냈습니다" + (returnNote == null ? "" : ": " + returnNote));
    }

    /** 본사가 돌려받아 정리할 상품이 남아 있는지 */
    public boolean isWaitingReturn() {
        return !status.isFinished() && wrongItems.stream().anyMatch(ChangeRequestWrongItem::isWaitingReturn);
    }

    public void startHandling(User admin) {
        this.status = ChangeRequestStatus.IN_PROGRESS;
        this.handledBy = admin;
        this.handledAt = LocalDateTime.now();
    }

    /** 본사가 확인했고, 확인한 품목이 모두 채워지거나 환불됐고, 잘못 간 상품도 정리했는지 */
    private boolean isSettled() {
        return isConfirmed()
                && wrongItems.stream().noneMatch(ChangeRequestWrongItem::isWaitingReturn)
                && items.stream().filter(ChangeRequestItem::isConfirmedProblem).map(ChangeRequestItem::getOrderDetail)
                .noneMatch(od -> od.remainingShortage() > 0 || od.resendPending() > 0);
    }

    /** 처리할 것이 남지 않았으면 완료로 바꾼다. 완료했으면 true */
    public boolean completeIfSettled(User actor) {
        if (status.isFinished() || !isSettled()) {
            return false;
        }
        this.status = ChangeRequestStatus.DONE;
        this.handledAt = LocalDateTime.now();
        addLog(actor, "처리할 것이 남지 않아 자동으로 완료되었습니다");
        return true;
    }

    /** 대상을 고르지 않고 보낸 요청에, 점주가 처리하면서 고른 대상을 적는다 */
    public void linkTarget(ChangeRequestRefType type, Long targetId, String label) {
        this.refType = type;
        this.refId = targetId;
        this.refLabel = label;
    }

    public void addLog(User actor, String message) {
        logs.add(new ChangeRequestLog(this, actor, message));
    }

    /**
     * 요청한 본인이 취소한다. 받는 쪽이 아직 손대지 않은 '접수' 상태에서만 된다.
     * (예치금 충전은 점주가 본사에 신청하면 '처리 중'이 되므로, 그 뒤에는 취소할 수 없다)
     */
    public void cancelByRequester(User user) {
        if (!requester.getId().equals(user.getId())) {
            throw new InoutException(ErrorCode.NOT_OWNER, "본인이 보낸 요청만 취소할 수 있습니다.");
        }
        if (status != ChangeRequestStatus.REQUESTED) {
            throw new InoutException(ErrorCode.INVALID_REQUEST_STATUS,
                    "처리가 시작된 요청은 취소할 수 없습니다. 새로고침 후 다시 확인해 주세요.");
        }
        this.status = ChangeRequestStatus.CANCELLED;
        this.handledAt = LocalDateTime.now();
    }
}
