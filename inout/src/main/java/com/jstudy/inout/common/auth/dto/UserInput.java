package com.jstudy.inout.common.auth.dto;

import com.jstudy.inout.common.auth.validation.HireDate;
import java.time.LocalDate;
import com.jstudy.inout.common.auth.validation.NewPassword;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserInput {

    @Email(message = "이메일 형식에 맞게 입력해 주세요.")
    @NotBlank(message = "이메일은 필수 항목입니다.")
    private String email;

    @NotBlank(message = "이름은 필수 항목입니다.")
    private String name;

    @NewPassword
    @NotBlank(message = "비밀번호는 필수 항목입니다.")
    private String password;

    @NotBlank(message = "비밀번호 확인은 필수 항목입니다.")
    private String confirmPassword;

    @Size(max = 20, message = "연락처는 최대 20자까지 입력해야 합니다.")
    @NotBlank(message = "연락처는 필수 항목입니다.")
    private String phone;

    /** 근무할 매장. 아직 정해지지 않았으면 null. 실제 소속은 본사가 승인할 때 정해진다 */
    private Long storeId;

    /** 신청 역할: EMPLOYEE | OWNER */
    @NotBlank(message = "역할을 골라 주세요.")
    private String role;

    /** 이메일 인증번호를 확인하고 받은 토큰 (한 번만 쓴다) */
    @NotBlank(message = "이메일 인증을 해 주세요.")
    private String emailToken;

    @AssertTrue(message = "개인정보 수집·이용에 동의해 주세요.")
    private boolean privacyAgreed;

    @NotNull(message = "생년월일은 필수 항목입니다.")
    private LocalDate birthday;

    /** 입사일. 직원으로 신청하면 꼭 적는다 (SignupRequestService) */
    @HireDate
    private LocalDate hireDate;
}

