package com.jstudy.inout.common.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 회원가입 이메일 인증 */
public final class EmailCodeDto {

    private EmailCodeDto() {
    }

    public record SendRequest(
            @NotBlank(message = "이메일은 필수 항목입니다.") @Email(message = "이메일 형식에 맞게 입력해 주세요.")
            @Size(max = 255, message = "이메일은 255자 이하로 입력해 주세요.") String email) {
    }

    public record VerifyRequest(
            @NotBlank(message = "이메일은 필수 항목입니다.") String email,
            @NotBlank(message = "인증번호를 입력해 주세요.") @Pattern(regexp = "^\\d{6}$", message = "인증번호 6자리를 입력해 주세요.") String code) {
    }

    /** 가입 화면의 근무할 매장 */
    public record StoreChoice(Long id, String name, String address) {
    }
}
