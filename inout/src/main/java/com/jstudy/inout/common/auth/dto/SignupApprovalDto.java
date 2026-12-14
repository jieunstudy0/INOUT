package com.jstudy.inout.common.auth.dto;

import com.jstudy.inout.common.auth.validation.HireDate;
import com.jstudy.inout.common.auth.entity.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 본사 [인사 → 가입 승인] */
public final class SignupApprovalDto {

    private SignupApprovalDto() {
    }

    /** 승인 대기 중인 가입 신청 한 줄. requested*: 가입자가 고른 값 (고르지 않았으면 null), provider: 소셜 가입이면 google 등 */
    public record Pending(Long userId, String name, String email, String phone, LocalDate birthday, LocalDate hireDate, LocalDateTime requestedAt,
                          String requestedRole, Long requestedStoreId, String requestedStoreName, String provider) {
        public static Pending from(User u) {
            return new Pending(u.getId(), u.getName(), u.getEmail(), u.getPhone(), u.getBirthday(), u.getHireDate(), u.getCreatedAt(),
                    u.getRequestedRole() == null ? null : u.getRequestedRole().name(),
                    u.getRequestedStore() == null ? null : u.getRequestedStore().getId(),
                    u.getRequestedStore() == null ? null : u.getRequestedStore().getName(),
                    u.getProvider());
        }
    }

    /**
     * 승인: role = EMPLOYEE | OWNER, status = ACTIVE | ON_LEAVE, storeId = 소속 매장, hireDate = 입사일 (직원만. 모르면 비운다).
     * 필드 이름은 검증 오류의 field 값이다 (화면 입력칸별 오류 표시).
     */
    public record ApproveRequest(
            @NotBlank(message = "역할을 골라 주세요.") String role,
            @NotNull(message = "소속 매장을 골라 주세요.") Long storeId,
            @NotBlank(message = "재직 상태를 골라 주세요.") String status,
            @HireDate LocalDate hireDate) {
    }

    public record RejectRequest(
            @NotBlank(message = "반려 사유를 입력해 주세요.") @Size(max = 255, message = "반려 사유는 255자 이하로 입력해 주세요.") String reason) {
    }
}
