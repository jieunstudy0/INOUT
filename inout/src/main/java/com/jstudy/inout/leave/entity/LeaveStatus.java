package com.jstudy.inout.leave.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum LeaveStatus {

    PENDING("대기"),
    APPROVED("승인"),
    REJECTED("반려"),
    HOLD("보류"),
    /** 신청한 뒤 직원의 요청으로 점주가 취소했다. 잔여 연차에서 빠지지 않고, 같은 날짜로 다시 신청할 수 있다 */
    CANCELLED("취소");

    private final String description;

    public boolean isProcessable() {
        return this == PENDING || this == HOLD;
    }

    /** 끝나서 날짜를 차지하지 않는 신청 (기간이 겹치는지 볼 때 뺀다) */
    public boolean isClosed() {
        return this == REJECTED || this == CANCELLED;
    }
}
