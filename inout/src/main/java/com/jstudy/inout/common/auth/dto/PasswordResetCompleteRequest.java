package com.jstudy.inout.common.auth.dto;

import com.jstudy.inout.common.auth.validation.NewPassword;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PasswordResetCompleteRequest {

    @NotBlank(message = "재설정 키는 필수입니다.")
    private String resetKey;

    @NotBlank(message = "새 비밀번호는 필수입니다.")
    @NewPassword
    private String newPassword;

    @NotBlank(message = "비밀번호 확인은 필수입니다.")
    private String confirmPassword;
}
