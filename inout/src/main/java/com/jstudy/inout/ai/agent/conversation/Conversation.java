package com.jstudy.inout.ai.agent.conversation;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

/**
 * 대화 하나. 화면에 다시 그릴 것과 AI에 다시 보낼 것을 따로 둔다.
 *
 * @param messages 화면 복원용
 * @param contents AI에 다시 보낼 Gemini contents
 */
public record Conversation(String id, List<ChatMessage> messages, List<JsonNode> contents) {

    static final int MAX_ENTRIES = 20;

    /** 최근 것만 남긴다 */
    Conversation trimmed() {
        return new Conversation(id,
                List.copyOf(messages.subList(Math.max(0, messages.size() - MAX_ENTRIES), messages.size())),
                List.copyOf(contents.subList(firstQuestion(contents), contents.size())));
    }

    /**
     * 최근 20개 안에서 가장 앞선 사용자 질문의 자리. 개수로만 자르면 도구 호출 없이 도구 결과로 시작할 수 있고,
     * 그러면 Gemini가 요청을 거절한다. 질문 하나가 20개를 넘으면 그 질문부터 통째로 남긴다.
     */
    private static int firstQuestion(List<JsonNode> contents) {
        int kept = contents.size();
        for (int i = contents.size() - 1; i >= 0; i--) {
            if (isQuestion(contents.get(i))) {
                if (contents.size() - i > MAX_ENTRIES) {
                    return kept == contents.size() ? i : kept;
                }
                kept = i;
            }
        }
        return kept;
    }

    private static boolean isQuestion(JsonNode content) {
        return "user".equals(content.path("role").asText()) && content.path("parts").path(0).has("text");
    }
}
