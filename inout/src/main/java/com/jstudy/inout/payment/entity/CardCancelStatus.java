package com.jstudy.inout.payment.entity;

/** 카드 충전 취소 요청의 상태 */
public enum CardCancelStatus {
    /** 점주가 요청함. 본사 확인을 기다림 */
    REQUESTED,
    /** 본사가 승인해 예치금을 먼저 줄였고, 결제사에 취소를 요청하는 중 (결과를 받지 못하면 여기 머문다) */
    CANCELLING,
    /** 카드 결제 취소까지 끝남 */
    DONE,
    /** 본사가 반려함 */
    REJECTED,
    /** 결제사가 취소를 거절함. 줄였던 예치금은 되돌렸다 */
    FAILED,
    /** 점주가 승인 전에 요청을 거둠 */
    WITHDRAWN;

    /** 아직 끝나지 않은 요청. 같은 결제 건에는 하나만 둔다 */
    public boolean isActive() {
        return this == REQUESTED || this == CANCELLING;
    }
}
