package com.jstudy.inout.common.auth.dto;

import com.jstudy.inout.common.auth.validation.NewPassword;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@AllArgsConstructor
@NoArgsConstructor
@Builder
@Data
public class UserInputPassword {

    @NotBlank(message = "현재 비밀번호는 필수 항목입니다.")
    private String password;

    @NewPassword
    @NotBlank(message = "신규 비밀번호는 필수 항목입니다.")
    private String newPassword;
}
