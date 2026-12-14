package com.jstudy.inout.contract.entity;

/** 계약서를 다루는 사람의 자격. 서명은 당사자인 직원과 점주만 한다. 본사는 조회와 수정만 한다 */
public enum ContractRole {
    WORKER, OWNER, HQ
}
