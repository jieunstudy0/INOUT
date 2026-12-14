package com.jstudy.inout.common.auth.entity;

import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 이메일 가입에서 신청하고, 본사가 가입 승인 때 정하는 역할. 본사 관리자는 여기서 고를 수 없다. */
@Getter
@RequiredArgsConstructor
public enum SignupRole {
    EMPLOYEE("ROLE_EMPLOYEE", "직원"),
    OWNER("ROLE_OWNER", "가맹점주");

    private final String roleName;
    private final String label;

    public static SignupRole fromApi(String raw) {
        for (SignupRole role : values()) {
            if (role.name().equals(raw)) {
                return role;
            }
        }
        throw new InoutException(ErrorCode.INVALID_SIGNUP_ROLE);
    }
}
