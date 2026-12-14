package com.jstudy.inout.ai.agent.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.tool.AgentTool;
import java.time.Duration;
import java.util.List;

/**
 * AI에 한 번 묻는 내용.
 *
 * @param contents  지금까지의 대화 (Gemini contents 형식)
 * @param tools     이번에 부를 수 있는 도구
 * @param timeLimit 질문 전체 제한 시간 중 남은 시간. 다시 시도까지 이 안에 끝낸다
 */
public record GeminiRequest(String systemPrompt, List<JsonNode> contents, List<AgentTool> tools, Duration timeLimit) {
}
