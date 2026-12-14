package com.jstudy.inout.ai.agent.dto;

import com.jstudy.inout.ai.agent.conversation.ChatMessage;
import java.util.List;

/** 새로고침 뒤 다시 그릴 대화 */
public record AgentConversationResponse(String conversationId, List<ChatMessage> messages) {
}
