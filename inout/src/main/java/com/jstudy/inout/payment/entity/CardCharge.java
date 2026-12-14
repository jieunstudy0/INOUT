package com.jstudy.inout.payment.entity;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.entity.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/**
 * 점주의 예치금 카드 충전 주문 (토스페이먼츠).
 * 결제창을 열기 전에 주문번호와 금액을 먼저 저장해 두고, 결제창에서 돌아오면 같은 금액인지 확인한 뒤 승인한다.
 * 화면이 보낸 금액을 믿지 않고 이 행의 금액으로 승인·충전한다.
 */
@Entity
@Table(name = "card_charge", uniqueConstraints = @UniqueConstraint(name = "uk_card_charge_order_id", columnNames = "order_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CardCharge extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 결제사에 보내는 주문번호 (영문·숫자·-, 6~64자) */
    @Column(name = "order_id", nullable = false, length = 64)
    private String orderId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_id", nullable = false)
    private Store store;

    /** 결제한 점주 */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false)
    private Long amount;

    /** VARCHAR로 둔다. MySQL ENUM이면 상태를 더할 때마다 칼럼을 바꿔야 한다 (ChangeRequest와 같은 방식) */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private CardChargeStatus status;

    /** 직원의 예치금 충전 요청에서 시작했으면 그 요청 번호 */
    @Column(name = "change_request_id")
    private Long changeRequestId;

    @Column(name = "payment_key", length = 200)
    private String paymentKey;

    /** 결제 수단 이름 (예: 카드, 간편결제) */
    @Column(length = 30)
    private String method;

    /** 가린 카드 번호 (예: 4330********123*) */
    @Column(name = "card_number", length = 30)
    private String cardNumber;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "receipt_url", length = 500)
    private String receiptUrl;

    @Column(name = "fail_code", length = 60)
    private String failCode;

    @Column(name = "fail_message", length = 255)
    private String failMessage;

    /** 지금까지 카드 결제를 취소한(돌려준) 금액. 여러 번 나눠 일부 취소할 수 있다 */
    @Column(name = "cancelled_amount", nullable = false)
    private Long cancelledAmount = 0L;

    @Builder
    public CardCharge(String orderId, Store store, User user, Long amount, Long changeRequestId) {
        this.orderId = orderId;
        this.store = store;
        this.user = user;
        this.amount = amount;
        this.changeRequestId = changeRequestId;
        this.status = CardChargeStatus.READY;
        this.cancelledAmount = 0L;
    }

    /** 아직 취소하지 않은 금액. 충전이 끝난 주문만 취소할 수 있다 */
    public long cancellableAmount() {
        if (status != CardChargeStatus.DONE) return 0L;
        return amount - (cancelledAmount == null ? 0L : cancelledAmount);
    }

    /** 카드 결제 일부(또는 전부)를 취소했다 */
    public void addCancelled(long cancelAmount) {
        if (cancelAmount <= 0 || cancelAmount > cancellableAmount()) {
            throw new IllegalStateException("취소할 수 있는 금액을 넘었습니다: " + cancelAmount);
        }
        this.cancelledAmount = (cancelledAmount == null ? 0L : cancelledAmount) + cancelAmount;
    }

    /** 결제창에서 돌아와 승인을 요청하기 직전. 같은 주문을 두 번 승인 요청하지 않게 상태를 먼저 바꾼다 */
    public void startConfirm(String paymentKey) {
        if (status != CardChargeStatus.READY) {
            throw new IllegalStateException("결제 대기 중인 주문만 승인할 수 있습니다: " + status);
        }
        this.paymentKey = paymentKey;
        this.status = CardChargeStatus.CONFIRMING;
    }

    public void complete(String method, String cardNumber, LocalDateTime approvedAt, String receiptUrl) {
        if (status != CardChargeStatus.CONFIRMING) {
            throw new IllegalStateException("승인 중인 주문만 완료할 수 있습니다: " + status);
        }
        this.method = method;
        this.cardNumber = cardNumber;
        this.approvedAt = approvedAt;
        this.receiptUrl = receiptUrl;
        this.status = CardChargeStatus.DONE;
    }

    /** 결제하지 못했다. 이미 끝난(DONE) 주문은 바꾸지 않는다 */
    public void fail(String code, String message) {
        if (status == CardChargeStatus.DONE) {
            throw new IllegalStateException("충전이 끝난 주문은 실패로 바꿀 수 없습니다.");
        }
        this.failCode = code;
        this.failMessage = message != null && message.length() > 255 ? message.substring(0, 255) : message;
        this.status = CardChargeStatus.FAILED;
    }
}
