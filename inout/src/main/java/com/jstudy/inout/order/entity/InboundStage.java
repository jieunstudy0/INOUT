package com.jstudy.inout.order.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 본사 입고 요청이 어디까지 왔는지. [상품·재고 › 입고]의 탭과 상세가 이 단계 하나로 나뉜다 */
@Getter
@RequiredArgsConstructor
public enum InboundStage {
    /** AI가 만든 초안이거나 품목을 고르는 중 — 아직 아무 데도 보내지 않았다 */
    DRAFT("AI 초안 검토"),
    /** 공장·협력사에 보냈고 아직 받아들이지 않았다 */
    REQUESTED("수락 대기"),
    /** 공장이 만들기 시작했거나 협력사가 보내 주기로 했다. 아직 창고에 다 들어오지 않았다 */
    ACCEPTED("입고 예정"),
    /** 본사 창고에 들어와 재고가 늘었다 */
    COMPLETED("입고 완료"),
    /** 본사가 반려했거나 공장·협력사가 거절했다 */
    CLOSED("취소 · 거절");

    private final String label;
}
