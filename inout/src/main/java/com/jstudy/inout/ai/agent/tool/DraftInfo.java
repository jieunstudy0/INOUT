package com.jstudy.inout.ai.agent.tool;

import com.jstudy.inout.ai.agent.link.NavLink;

/** 만든 초안. 확정은 사람이 reviewLink의 기존 화면에서 한다 */
public record DraftInfo(DraftType type, String summary, NavLink reviewLink) {
}
