package com.jstudy.inout.leave.entity;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@Table(name = "annual_leave")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AnnualLeave extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "leave_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /**
     * 연차를 쓴 매장 — 신청할 때 직원의 소속 매장을 적어 둔다.
     * 직원이 나중에 다른 매장으로 옮기거나 퇴사해도 "어느 매장에서 쓴 연차인지"가 바뀌지 않는다.
     * 예전 신청은 서버 시작 때 LeaveStoreBackfillRunner가 직원의 지금 매장으로 채운다.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_id")
    private Store store;

    @Column(nullable = false)
    private LocalDate startDate;

    @Column(nullable = false)
    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private LeaveType type;

    @Column(length = 500)
    private String reason;

    /** 상태가 늘어날 때 MySQL ENUM 칼럼이면 새 값이 저장되지 않아 VARCHAR로 둔다 (LeaveStatusColumnRunner가 예전 칼럼을 넓힌다) */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private LeaveStatus status;

    @Column(length = 500)
    private String rejectReason;

    /** 점주가 보류한 사유 (보류 상태일 때만 남는다) */
    @Column(name = "hold_reason", length = 500)
    private String holdReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "processor_id")
    private User processor;

    private LocalDateTime processedAt;

    @Builder
    public AnnualLeave(
            User user,
            LocalDate startDate,
            LocalDate endDate,
            LeaveType type,
            String reason) {
        this.user = user;
        this.store = user != null ? user.getStore() : null;
        this.startDate = startDate;
        this.endDate = endDate;
        this.type = type;
        this.reason = reason;
        this.status = LeaveStatus.PENDING;
    }

    public void approve(User processor) {
        this.status = LeaveStatus.APPROVED;
        this.processor = processor;
        this.processedAt = LocalDateTime.now();
        this.rejectReason = null;
        this.holdReason = null;
    }

    public void reject(User processor, String rejectReason) {
        this.status = LeaveStatus.REJECTED;
        this.processor = processor;
        this.processedAt = LocalDateTime.now();
        this.rejectReason = rejectReason;
        this.holdReason = null;
    }

    /** 점주가 날짜·종류를 바꾸고 승인한다 (이미 승인한 연차도 바꿀 수 있다) */
    public void changePeriod(User processor, LocalDate startDate, LocalDate endDate, LeaveType type) {
        this.startDate = startDate;
        this.endDate = endDate;
        this.type = type;
        approve(processor);
    }

    public void cancel(User processor) {
        this.status = LeaveStatus.CANCELLED;
        this.processor = processor;
        this.processedAt = LocalDateTime.now();
        this.rejectReason = null;
        this.holdReason = null;
    }

    /** 보류: 사유가 필요하다 (검사는 서비스에서). 보류한 신청은 나중에 승인·반려할 수 있다. */
    public void hold(User processor, String holdReason) {
        this.status = LeaveStatus.HOLD;
        this.processor = processor;
        this.processedAt = LocalDateTime.now();
        this.rejectReason = null;
        this.holdReason = holdReason;
    }
}
