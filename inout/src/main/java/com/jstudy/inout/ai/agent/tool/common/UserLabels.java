package com.jstudy.inout.ai.agent.tool.common;

import com.jstudy.inout.common.auth.entity.UserStatus;

/** 사람의 상태를 화면과 같은 말로 */
public final class UserLabels {

    private UserLabels() {
    }

    public static String of(UserStatus status) {
        return switch (status) {
            case ACTIVE -> "재직";
            case ON_LEAVE -> "휴직";
            case RESIGNED -> "퇴사";
            case PENDING -> "가입 승인 대기";
        };
    }
}
