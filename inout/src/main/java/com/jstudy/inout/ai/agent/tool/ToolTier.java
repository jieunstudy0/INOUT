package com.jstudy.inout.ai.agent.tool;

/** 도구 등급. 확정(승인·결제·삭제)하는 도구는 만들지 않으므로 등급도 두지 않는다. */
public enum ToolTier {
    /** 조회만 한다 */
    READ,
    /** 사람이 기존 화면에서 확정해야 하는 초안만 만든다 */
    DRAFT
}
