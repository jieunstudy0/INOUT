package com.jstudy.inout.ai.agent.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Supplier;

/** 정해 둔 답을 차례로 주는 가짜 AI. 틀리거나 악의적인 도구 호출을 서버가 어떻게 막는지 본다 */
public class ScriptedGeminiAgentClient implements GeminiAgentClient {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final Deque<Supplier<GeminiReply>> script = new ArrayDeque<>();
    public final List<GeminiRequest> requests = new ArrayList<>();
    public boolean configured = true;

    public void reset() {
        script.clear();
        requests.clear();
        configured = true;
    }

    public ScriptedGeminiAgentClient says(String text) {
        return then(() -> new GeminiReply(JSON.createObjectNode().put("role", "model"), text, List.of()));
    }

    /** 도구 이름과 입력값(JSON)을 번갈아 적는다. 여러 개면 한 번에 부른 것이다 */
    public ScriptedGeminiAgentClient calls(String... namesAndArgs) {
        return then(() -> callReply(namesAndArgs));
    }

    public ScriptedGeminiAgentClient then(Supplier<GeminiReply> reply) {
        script.add(reply);
        return this;
    }

    @Override
    public boolean isConfigured() {
        return configured;
    }

    @Override
    public GeminiReply generate(GeminiRequest request) {
        requests.add(request);
        if (script.isEmpty()) {
            throw new AssertionError("정해 둔 답보다 많이 불렀습니다");
        }
        return script.poll().get();
    }

    /** 지금까지 AI에 보낸 대화 전체 (안내문 제외) */
    public String sentContents() {
        return requests.stream().map(r -> r.contents().toString()).toList().toString();
    }

    /** 마지막 요청에서 AI가 받은 n번째 도구 결과 */
    public JsonNode lastToolResult(int index) {
        List<JsonNode> contents = requests.get(requests.size() - 1).contents();
        return contents.get(contents.size() - 1).path("parts").path(index).path("functionResponse");
    }

    public static GeminiReply callReply(String... namesAndArgs) {
        ObjectNode content = JSON.createObjectNode().put("role", "model");
        ArrayNode parts = content.putArray("parts");
        List<GeminiReply.FunctionCall> calls = new ArrayList<>();
        for (int i = 0; i < namesAndArgs.length; i += 2) {
            JsonNode args = read(namesAndArgs[i + 1]);
            String id = "call-" + (i / 2 + 1);
            parts.addObject().put("thoughtSignature", "SIGN").putObject("functionCall")
                    .put("id", id).put("name", namesAndArgs[i]).set("args", args);
            calls.add(new GeminiReply.FunctionCall(id, namesAndArgs[i], args));
        }
        return new GeminiReply(content, "", calls);
    }

    private static JsonNode read(String json) {
        try {
            return JSON.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }
}
