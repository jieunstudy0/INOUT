package com.jstudy.inout.order.entity;

/** 협력사에 보낸 입고 요청의 답. 자체 공장은 [생산 시작]이 수락이라 쓰지 않는다 */
public enum SupplierReply {
    /** 보냈고 아직 답이 없음 */
    WAITING,
    /** 협력사가 보내 주기로 함 (이때 본사 창고로 오는 배송이 시작된다) */
    ACCEPTED
}
