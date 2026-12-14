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
 * 카드 충전 취소(환불) 요청. 점주가 요청하고 본사가 승인하면 예치금을 먼저 줄인 뒤 카드 결제를 취소한다.
 * 카드로 낸 돈은 원래 카드로만 돌려준다 (계좌로 돌려주면 카드로 현금을 만드는 길이 된다).
 */
@Entity
@Table(name = "card_charge_cancel", indexes = {
        @Index(name = "idx_card_charge_cancel_charge", columnList = "card_charge_id"),
        @Index(name = "idx_card_charge_cancel_status", columnList = "status")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CardChargeCancel extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "card_charge_id", nullable = false)
    private CardCharge cardCharge;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_id", nullable = false)
    private Store store;

    /** 취소를 요청한 점주 */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requester_id", nullable = false)
    private User requester;

    @Column(nullable = false)
    private Long amount;

    @Column(nullable = false, length = 300)
    private String reason;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private CardCancelStatus status;

    /** 승인·반려한 본사 관리자 */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "processor_id")
    private User processor;

    @Column(name = "reject_reason", length = 300)
    private String rejectReason;

    @Column(name = "fail_code", length = 60)
    private String failCode;

    @Column(name = "fail_message", length = 255)
    private String failMessage;

    /** 끝난 시각 (완료·반려·실패·거둠) */
    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    /** 결제사 응답을 기다리는 최대 시간(연결 5초 + 응답 60초)보다 조금 길게 */
    public static final long IN_FLIGHT_SECONDS = 70;

    // ── 취소 진행 기록 (본사 상세 화면의 단계 표시) ──

    /** 본사가 승인한 시각 = 예치금을 먼저 뺀 시각 */
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    /** 승인 때 예치금에서 뺀 거래 내역 번호 (deposit_history) */
    @Column(name = "deduct_history_id")
    private Long deductHistoryId;

    /** 결제사가 거절해 예치금을 되돌린 거래 내역 번호 */
    @Column(name = "revert_history_id")
    private Long revertHistoryId;

    /** 결제사에 취소를 요청한 횟수 (응답을 못 받아 다시 누르면 늘어난다) */
    @Column(name = "gateway_attempts", nullable = false)
    private int gatewayAttempts = 0;

    @Column(name = "last_attempt_at")
    private LocalDateTime lastAttemptAt;

    /** 마지막 요청이 결과를 받지 못한 이유 (응답 없음). 결과를 받으면 지운다 */
    @Column(name = "last_attempt_error", length = 255)
    private String lastAttemptError;

    /** 결제사가 알려 준 취소 시각과 취소 거래 키 */
    @Column(name = "canceled_at")
    private LocalDateTime canceledAt;

    @Column(name = "transaction_key", length = 64)
    private String transactionKey;

    @Builder
    public CardChargeCancel(CardCharge cardCharge, User requester, Long amount, String reason) {
        this.cardCharge = cardCharge;
        this.store = cardCharge.getStore();
        this.requester = requester;
        this.amount = amount;
        this.reason = reason;
        this.status = CardCancelStatus.REQUESTED;
    }

    /** 본사가 승인했다. 예치금을 줄인 뒤 결제사에 취소를 요청한다 */
    public void startCancel(User admin, Long deductHistoryId) {
        requireStatus(CardCancelStatus.REQUESTED);
        this.processor = admin;
        this.deductHistoryId = deductHistoryId;
        this.approvedAt = LocalDateTime.now();
        this.status = CardCancelStatus.CANCELLING;
    }

    /** 결제사에 취소를 요청하기 직전 */
    public void recordAttempt() {
        requireStatus(CardCancelStatus.CANCELLING);
        this.gatewayAttempts++;
        this.lastAttemptAt = LocalDateTime.now();
        this.lastAttemptError = null;   // 이번 시도의 결과를 기다린다 (응답을 못 받으면 다시 채운다)
    }

    /**
     * 결제사에 보낸 취소가 아직 끝나지 않았을 수 있는가.
     * 보낸 지 IN_FLIGHT_SECONDS가 안 됐고 '응답 못 받음'도 남지 않았으면 다른 요청이 결제사 응답을 기다리는 중이다.
     * 이때 같은 취소를 또 보내면 결제사는 409(처리 중)로 답한다 — 다시 보내지 않고 기다리게 한다.
     */
    public boolean attemptInFlight(LocalDateTime now) {
        return status == CardCancelStatus.CANCELLING && lastAttemptAt != null && lastAttemptError == null
                && lastAttemptAt.isAfter(now.minusSeconds(IN_FLIGHT_SECONDS));
    }

    /** 결제사 응답을 받지 못했다 ('취소 중' 그대로) */
    public void recordAttemptError(String message) {
        this.lastAttemptError = message != null && message.length() > 255 ? message.substring(0, 255) : message;
    }

    public void complete(LocalDateTime canceledAt, String transactionKey) {
        requireStatus(CardCancelStatus.CANCELLING);
        this.canceledAt = canceledAt;
        this.transactionKey = transactionKey;
        this.lastAttemptError = null;
        this.status = CardCancelStatus.DONE;
        this.processedAt = LocalDateTime.now();
    }

    /** 결제사가 취소를 거절했다 */
    public void fail(String code, String message, Long revertHistoryId) {
        requireStatus(CardCancelStatus.CANCELLING);
        this.revertHistoryId = revertHistoryId;
        this.lastAttemptError = null;
        this.failCode = code;
        this.failMessage = message != null && message.length() > 255 ? message.substring(0, 255) : message;
        this.status = CardCancelStatus.FAILED;
        this.processedAt = LocalDateTime.now();
    }

    public void reject(User admin, String reason) {
        requireStatus(CardCancelStatus.REQUESTED);
        this.processor = admin;
        this.rejectReason = reason;
        this.status = CardCancelStatus.REJECTED;
        this.processedAt = LocalDateTime.now();
    }

    public void withdraw() {
        requireStatus(CardCancelStatus.REQUESTED);
        this.status = CardCancelStatus.WITHDRAWN;
        this.processedAt = LocalDateTime.now();
    }

    private void requireStatus(CardCancelStatus expected) {
        if (status != expected) {
            throw new IllegalStateException("취소 요청 상태가 " + expected + "가 아닙니다: " + status);
        }
    }
}
