package com.jstudy.inout.request.entity;

/**
 * 매장의 수정 요청 목록에서 나눠 보는 단계. 마지막으로 끝낸 일로 정한다 (한 요청은 한 단계에만 있다).
 * 저장하지 않고 조회할 때 정한다 — ChangeRequestRepository.STEP
 */
public enum RequestStep {
    /** 요청 접수: 보내기만 했다. 재고로 처리하지 않는 요청은 끝날 때까지 여기 있다 */
    REQUESTED,
    /** 수령 확인: 매장이 받은 수량을 적었다. 본사가 수량을 확인할 차례 */
    RECEIVED,
    /** 본사 수량 확인: 재고에 반영했다. 다시 보내기·환불·돌려받기가 남았다 */
    COUNTED,
    /** 처리 완료: 완료·반려·취소 */
    FINISHED
}
