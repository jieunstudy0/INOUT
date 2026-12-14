package com.jstudy.inout.order.service;

import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;

/** 반려·대기 사유 검사: 비어 있으면 안 되고 200자까지 (본사와 점주가 같은 규칙을 쓴다) */
final class ProcessReason {

    private static final int MAX_LENGTH = 200;

    private ProcessReason() {
    }

    static String require(String reason, ErrorCode missing, String name) {
        if (reason == null || reason.isBlank()) {
            throw new InoutException(missing, name + "를 입력해 주세요.");
        }
        String trimmed = reason.trim();
        if (trimmed.length() > MAX_LENGTH) {
            throw new InoutException(missing, name + "는 " + MAX_LENGTH + "자 이하로 입력해 주세요.");
        }
        return trimmed;
    }
}
