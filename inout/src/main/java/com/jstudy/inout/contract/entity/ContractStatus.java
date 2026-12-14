package com.jstudy.inout.contract.entity;

import java.util.EnumSet;
import java.util.Set;

/**
 * 근로계약서의 상태. 직원이 쓰고(DRAFT) → 두 사람이 서명하면 체결(SIGNED)된다.
 * 서명을 기다리는 동안 누가 내용을 고치면 서명이 모두 풀리고 직원 확인부터 다시 한다.
 */
public enum ContractStatus {
    /** 직원이 쓰는 중. 직원에게만 보인다 */
    DRAFT,
    WAITING_WORKER,
    WAITING_OWNER,
    /** 두 사람이 서명한 지금의 계약. 더는 고칠 수 없다 */
    SIGNED,
    /** 변경 계약이 체결되어 지난 계약이 된 것 */
    REPLACED,
    CANCELLED;

    /** 아직 끝나지 않은 계약서 (한 사람에게 하나만 있을 수 있다) */
    public static final Set<ContractStatus> OPEN = EnumSet.of(DRAFT, WAITING_WORKER, WAITING_OWNER);

    public boolean isWaiting() {
        return this == WAITING_WORKER || this == WAITING_OWNER;
    }
}
