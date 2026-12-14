package com.jstudy.inout.ai.agent.client;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

/**
 * AI의 답.
 *
 * @param modelContent  받은 content 그대로. 다음 요청에 고치지 않고 다시 넣는다 (thoughtSignature가 들어 있다)
 * @param text          사용자에게 할 말. 없으면 빈 글
 * @param functionCalls 부르려는 도구들. 없으면 답이 끝난 것이다
 */
public record GeminiReply(JsonNode modelContent, String text, List<FunctionCall> functionCalls) {

    /** @param id 있으면 도구 결과(functionResponse)에 똑같이 넣어야 한다. 없으면 null */
    public record FunctionCall(String id, String name, JsonNode args) {
    }
}
