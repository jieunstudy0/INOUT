package com.jstudy.inout.ai.agent.conversation;

import com.jstudy.inout.ai.agent.link.NavLink;
import com.jstudy.inout.ai.agent.dto.AgentDraft;
import java.time.LocalDateTime;
import java.util.List;

/** 화면에 다시 그릴 말풍선 하나. role은 user 또는 assistant */
public record ChatMessage(String role, String text, List<NavLink> links, List<AgentDraft> drafts, LocalDateTime createdAt) {

    public static ChatMessage user(String text, LocalDateTime createdAt) {
        return new ChatMessage("user", text, List.of(), List.of(), createdAt);
    }

    public static ChatMessage assistant(String text, List<NavLink> links, List<AgentDraft> drafts, LocalDateTime createdAt) {
        return new ChatMessage("assistant", text, links, drafts, createdAt);
    }
}
