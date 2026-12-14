package com.jstudy.inout.leave.entity;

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
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 직원이 임시저장한 연차 신청서. 본인만 본다.
 *
 * 연차 신청(AnnualLeave)의 상태로 두지 않고 테이블을 나눴다. 같은 테이블이면 점주·본사 목록, 날짜 겹침 검사, 수정 요청 대상 등
 * 연차를 읽는 모든 곳에서 빼야 하고, 한 곳만 빠뜨려도 신청하지 않은 연차가 점주에게 보인다.
 */
@Entity
@Getter
@Table(name = "leave_draft")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LeaveDraft extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false)
    private LocalDate startDate;

    @Column(nullable = false)
    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private LeaveType type;

    @Column(length = 500)
    private String reason;

    public LeaveDraft(User user, LocalDate startDate, LocalDate endDate, LeaveType type, String reason) {
        this.user = user;
        change(startDate, endDate, type, reason);
    }

    public void change(LocalDate startDate, LocalDate endDate, LeaveType type, String reason) {
        this.startDate = startDate;
        this.endDate = endDate;
        this.type = type;
        this.reason = reason;
    }
}
