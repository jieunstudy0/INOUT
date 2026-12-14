package com.jstudy.inout.common.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 내 정보 수정 (본인). 본인이 바꿀 수 있는 것은 핸드폰 번호뿐이다.
 * 이름·소속 매장은 본사·점주가 회원/직원 관리에서 바꾸고, 비밀번호는 현재 비밀번호를 확인하는 별도 API(PATCH /profile/password)로만 바꾼다.
 * (예전에는 이름·매장명·비밀번호도 받아, 직원이 매장명만 적으면 다른 매장으로 옮겨 갈 수 있었다)
 */
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class UserProfileUpdateRequest {

    @NotBlank(message = "핸드폰 번호는 필수 입력입니다.")
    private String phone;
}
