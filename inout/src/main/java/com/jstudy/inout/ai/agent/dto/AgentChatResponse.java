package com.jstudy.inout.ai.agent.dto;

import com.jstudy.inout.ai.agent.link.NavLink;
import java.util.List;

/**
 * 답변 하나.
 *
 * @param links 화면에 그릴 버튼 순서 그대로. 항상 1개 이상
 * @param steps 답을 만들며 확인한 일
 */
public record AgentChatResponse(String conversationId, String answer, List<NavLink> links,
                                List<AgentDraft> drafts, List<AgentStep> steps) {
}
