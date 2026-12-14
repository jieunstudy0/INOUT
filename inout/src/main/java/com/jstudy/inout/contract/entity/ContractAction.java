package com.jstudy.inout.contract.entity;

/** 계약서에 남는 기록의 종류 */
public enum ContractAction {
    SIGNED, EDITED,
    /** 체결된 계약서를 고쳐 변경 계약을 새로 만듦 */
    REVISED,
    COMPLETED, CANCELLED
}
