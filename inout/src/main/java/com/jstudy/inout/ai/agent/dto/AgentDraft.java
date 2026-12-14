package com.jstudy.inout.ai.agent.dto;

import com.jstudy.inout.ai.agent.tool.DraftType;

/** 초안 카드 하나. reviewLinkId는 같은 답변의 links에 있는 버튼 번호 */
public record AgentDraft(DraftType type, String summary, String reviewLinkId) {
}
