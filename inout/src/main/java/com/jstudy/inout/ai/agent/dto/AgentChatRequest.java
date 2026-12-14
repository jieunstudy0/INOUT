package com.jstudy.inout.ai.agent.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;

/**
 * 질문 하나.
 *
 * @param conversationId 이어 갈 대화. 없거나 만료됐거나 내 것이 아니면 새 대화를 만든다
 * @param page           지금 보는 화면. "이 주문"이 무엇인지 알려 주는 힌트일 뿐 권한을 주지 않는다
 */
public record AgentChatRequest(
        String conversationId,
        @NotBlank(message = "질문을 입력해 주세요.")
        @Size(max = 500, message = "질문은 500자까지 쓸 수 있습니다.") String message,
        @Valid Page page) {

    /** @param path App.jsx의 경로 모양 (예: /owner/orders/:orderId) */
    public record Page(
            @Size(max = 100, message = "화면 경로가 너무 깁니다.") String path,
            @Size(max = 5, message = "화면 정보가 너무 많습니다.") Map<String, String> params) {
    }
}
