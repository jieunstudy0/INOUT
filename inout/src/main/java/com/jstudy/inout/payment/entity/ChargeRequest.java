package com.jstudy.inout.payment.entity;

import com.jstudy.inout.common.auth.entity.User;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChargeRequest {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User requestUser; 

    private Long amount;

    /** 신청한 때의 매장. 승인하면 이 매장에 넣는다 (예전 신청은 null — 신청한 점주의 지금 매장) */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_id")
    private com.jstudy.inout.common.auth.entity.Store store;

    @Enumerated(EnumType.STRING)
    private ChargeStatus status; 

    private LocalDateTime requestDate;
    private LocalDateTime processDate;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "processor_id")
    private User processor; 

    private String rejectReason; 

    /** 충전이 필요한 이유 (본사가 보고 판단한다) */
    @Column(name = "reason", length = 500)
    private String reason;

    /** 직원의 예치금 충전 요청(수정 요청)에서 시작한 신청이면 그 요청 ID — 본사 처리 결과를 직원 요청에도 반영한다 */
    @Column(name = "change_request_id")
    private Long changeRequestId;

    /** 본사가 실제로 승인한 금액. 신청 금액(amount)과 다르면 조건부 승인이다. 승인 전·예전 승인은 null */
    @Column(name = "approved_amount")
    private Long approvedAmount;

    /** 신청 금액을 바꿔 승인한 사유 (조정했을 때만) */
    @Column(name = "adjust_reason", length = 500)
    private String adjustReason;

    @Builder
    public ChargeRequest(User requestUser, Long amount, String reason, Long changeRequestId) {
        this.requestUser = requestUser;
        this.store = requestUser != null ? requestUser.getStore() : null;
        this.amount = amount;
        this.reason = reason;
        this.changeRequestId = changeRequestId;
        this.status = ChargeStatus.PENDING;
        this.requestDate = LocalDateTime.now();
    }

    /**
     * 승인. approvedAmount가 신청 금액과 다르면 조건부 승인이고 adjustReason이 남는다.
     * 금액·사유 검사는 서비스가 먼저 한다.
     */
    public void approve(User processor, long approvedAmount, String adjustReason) {
        this.status = ChargeStatus.APPROVED;
        this.processor = processor;
        this.processDate = LocalDateTime.now();
        this.approvedAmount = approvedAmount;
        this.adjustReason = adjustReason;
    }

    /** 실제로 지급한(지급할) 금액: 승인 금액이 있으면 그것, 없으면 신청 금액 (예전 승인 기록) */
    public long effectiveAmount() {
        return approvedAmount != null ? approvedAmount : amount;
    }

    public boolean isAdjusted() {
        return approvedAmount != null && !approvedAmount.equals(amount);
    }

    public void reject(User processor, String reason) {
        this.status = ChargeStatus.REJECTED;
        this.processor = processor;
        this.rejectReason = reason;
        this.processDate = LocalDateTime.now();
    }
}