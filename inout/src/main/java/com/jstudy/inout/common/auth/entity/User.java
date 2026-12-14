package com.jstudy.inout.common.auth.entity;

import org.hibernate.type.SqlTypes;
import org.hibernate.annotations.JdbcTypeCode;
import com.jstudy.inout.common.entity.BaseTimeEntity;
import jakarta.persistence.*;
import java.util.List;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
public class User extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "user_id")
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String password;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String phone;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_id")
    private Store store;

    @Column(nullable = false)
    private LocalDate birthday;

    /** 입사일 (입사 예정일일 수도 있다). 직원이 가입할 때 적고 본사·점주가 고친다. 점주와, 입사일을 받기 전에 만든 계정은 비어 있다 */
    @Column(name = "hire_date")
    private LocalDate hireDate;

    /** 직원 사진 경로 (/uploads/...). 직원 목록·상세 화면에 보인다. */
    @Column(name = "profile_image_url", length = 255)
    private String profileImageUrl;

    /** 가입할 때 고른 근무할 매장. 승인 화면에 미리 골라 주기만 하고, 승인이 끝나면 비운다 (실제 소속은 store) */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requested_store_id")
    private Store requestedStore;

    /** 가입할 때 신청한 역할. 승인 전에는 아무 권한도 주지 않으며, 승인이 끝나면 비운다 */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "requested_role", length = 20)
    private SignupRole requestedRole;

    /** 개인정보 수집·이용에 동의한 시각 (동의를 받기 전에 만든 계정은 비어 있다) */
    @Column(name = "privacy_agreed_at")
    private LocalDateTime privacyAgreedAt;

    @Column(length = 30)
    private String provider;

    @Column(length = 100)
    private String providerId;
    
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private UserStatus status = UserStatus.ACTIVE;
    

    // UserRole은 항상 UserRoleRepository로 직접 저장/삭제한다 (User 그래프를 통한 cascade 저장은 사용하지 않음).
    // cascade=ALL로 두면 로그인 시 userRoles 지연 로딩 과정에서 Hibernate가 flush-time cascade로
    // User 자신을 detached 상태로 오인해 재저장을 시도하다 PersistentObjectException을 던지는 문제가 있었다.
    @OneToMany(mappedBy = "user", fetch = FetchType.LAZY)
    @Builder.Default
    private List<UserRole> userRoles = new ArrayList<>();

    @Column
    private boolean passwordResetYn = false;

    @Column
    private String passwordResetKey;

    @Column
    private LocalDateTime passwordResetLimit;

    @Column(nullable = false)
    @Builder.Default
    private boolean deleted = false;

    @Column(nullable = false)
    @Builder.Default
    private int loginFailCount = 0;

    @Column(nullable = false)
    @Builder.Default
    private boolean isLocked = false;
    
    @Column
    private LocalDateTime lockedAt;

    /** 1일 예치금 사용 한도 (null = 제한 없음) */
    @Column(name = "daily_deposit_limit")
    private Long dailyDepositLimit;

    /** 오늘 사용한 예치금 누적액 */
    @Column(name = "today_used_deposit", nullable = false)
    @Builder.Default
    private Long todayUsedDeposit = 0L;
    
    public void increaseFailedAttempt() {
        this.loginFailCount++; 
        if (this.loginFailCount >= 5) {
            this.isLocked = true;
            this.lockedAt = LocalDateTime.now();
        }
    }

    public void resetLoginAttributes() {
        this.loginFailCount = 0; 
        this.isLocked = false;
        this.lockedAt = null;
    }

    public void updateInfo(String phone, Store store) {
        this.phone = phone;
        this.store = store;
    }

    public Long getId() {
        return this.id;
    }

    public void changePassword(String encodedPassword) {
        this.password = encodedPassword;
    }

    /** 비밀번호 재설정 링크 유효 시간(분) */
    public static final int PASSWORD_RESET_VALID_MINUTES = 30;

    public void setPasswordResetInfo(String resetKey) {
        this.passwordResetYn = true;
        this.passwordResetKey = resetKey;
        this.passwordResetLimit = LocalDateTime.now().plusMinutes(PASSWORD_RESET_VALID_MINUTES);
    }

    public void clearPasswordResetInfo() {
        this.passwordResetKey = null;
        this.passwordResetYn = false;
        this.passwordResetLimit = null;
    }

    /** 재설정 링크 만료 여부. updatedAt은 다른 필드 변경에도 갱신되므로 전용 필드로 판단한다. */
    public boolean isPasswordResetExpired(LocalDateTime now) {
        return this.passwordResetLimit == null || this.passwordResetLimit.isBefore(now);
    }
    
    
    /** 본인이 바꿀 수 있는 정보는 핸드폰 번호뿐이다 (이름·소속 매장은 본사·점주가 관리 화면에서 바꾼다). */
    public void changePhone(String phone) {
        this.phone = phone;
    }
    
    /**
     * 재직 상태·소속 매장 갱신.
     * RESIGNED(퇴사) 시 Soft Delete: deleted=true, store=null (지점 통계·소속에서 분리).
     * 과거 발주/문의 FK는 User 행을 유지하므로 보존된다.
     */
    /** 점주·본사가 직원 기본 정보(이름·연락처·사진·입사일)를 바꾼다. */
    public void changeBasicInfo(String name, String phone, String profileImageUrl, LocalDate hireDate) {
        this.name = name;
        this.phone = phone;
        this.profileImageUrl = profileImageUrl;
        this.hireDate = hireDate;
    }

    /** 가입 신청 접수(이메일·소셜): 본사 승인 전까지 로그인할 수 없고 매장도 없다. 고른 매장·역할은 신청 내용으로만 남긴다 */
    public void requestSignup(Store requestedStore, SignupRole requestedRole, LocalDate hireDate, LocalDateTime privacyAgreedAt) {
        this.status = UserStatus.PENDING;
        this.store = null;
        this.requestedStore = requestedStore;
        this.requestedRole = requestedRole;
        this.hireDate = hireDate;
        this.privacyAgreedAt = privacyAgreedAt;
    }

    /** 본사 가입 승인: 재직 상태·소속 매장·입사일을 확정하고, 다 쓴 신청 내용은 비운다 */
    public void approveSignup(UserStatus status, Store store, LocalDate hireDate) {
        updateStatusAndStore(status, store);
        this.hireDate = hireDate;
        this.requestedStore = null;
        this.requestedRole = null;
    }

    public boolean isPendingSignup() {
        return status == UserStatus.PENDING;
    }

    public void updateStatusAndStore(UserStatus status, Store store) {
        this.status = status;

        if (status == UserStatus.RESIGNED) {
            this.deleted = true;
            this.store = null;
        } else {
            this.deleted = false;
            this.store = store;
        }
    }

    public void updateSocialProfile(String provider, String providerId) {
        this.provider = provider;
        this.providerId = providerId;
    }

    /** 소셜 가입 신청 때 실명·전화·생년월일을 채운다. */
    public void completeSocialOnboarding(String name, String phone, LocalDate birthday) {
        this.name = name;
        this.phone = phone;
        this.birthday = birthday;
    }

    /** 1일 한도 설정. null이면 무제한. */
    public void updateDailyDepositLimit(Long dailyDepositLimit) {
        if (dailyDepositLimit != null && dailyDepositLimit < 0) {
            throw new IllegalArgumentException("1일 예치금 한도는 0 이상이어야 합니다.");
        }
        this.dailyDepositLimit = dailyDepositLimit;
    }

    /** 잔여 1일 한도 (무제한이면 Long.MAX_VALUE) */
    public long remainingDailyDepositLimit() {
        if (this.dailyDepositLimit == null) {
            return Long.MAX_VALUE;
        }
        long used = this.todayUsedDeposit != null ? this.todayUsedDeposit : 0L;
        return Math.max(0L, this.dailyDepositLimit - used);
    }

    /**
     * 결제 전 1일 한도 검증.
     * @throws IllegalStateException 한도 초과 시
     */
    public void assertCanUseDeposit(long amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("사용 금액은 0 이상이어야 합니다.");
        }
        if (this.dailyDepositLimit == null) {
            return;
        }
        long used = this.todayUsedDeposit != null ? this.todayUsedDeposit : 0L;
        if (used + amount > this.dailyDepositLimit) {
            throw new IllegalStateException("1일 예치금 사용 한도를 초과했습니다");
        }
    }

    /** 1일 한도 검증 후 오늘 사용액 누적 */
    public void consumeDailyDeposit(long amount) {
        assertCanUseDeposit(amount);
        long used = this.todayUsedDeposit != null ? this.todayUsedDeposit : 0L;
        this.todayUsedDeposit = used + amount;
    }

    public void resetTodayUsedDeposit() {
        this.todayUsedDeposit = 0L;
    }
    
}