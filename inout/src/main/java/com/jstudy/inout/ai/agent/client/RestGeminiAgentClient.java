package com.jstudy.inout.ai.agent.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstudy.inout.ai.agent.tool.AgentTool;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Gemini generateContent를 도구 목록과 함께 부른다.
 * 503·429·연결 실패·깨진 답은 한 번 더 시도하되, 남은 시간({@link GeminiRequest#timeLimit})을 넘기지 않는다.
 * 요청과 응답에는 매장 데이터가 있어 본문을 로그에 남기지 않는다.
 */
@Slf4j
@Component
public class RestGeminiAgentClient implements GeminiAgentClient {

    private static final String GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models/";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(30);
    private static final int MAX_ATTEMPTS = 2;
    private static final long RETRY_BASE_WAIT_MS = 1_500L;
    private static final double TEMPERATURE = 0.2;

    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String model;
    private final String baseUrl;
    private final long retryBaseWaitMs;

    @Autowired
    public RestGeminiAgentClient(ObjectMapper objectMapper,
                                 @Value("${gemini.api-key:}") String apiKey,
                                 @Value("${gemini.model:gemini-2.5-flash}") String model) {
        this(objectMapper, apiKey, model, GEMINI_BASE_URL, RETRY_BASE_WAIT_MS);
    }

    RestGeminiAgentClient(ObjectMapper objectMapper, String apiKey, String model, String baseUrl, long retryBaseWaitMs) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
        this.model = model;
        this.baseUrl = baseUrl;
        this.retryBaseWaitMs = retryBaseWaitMs;
    }

    @Override
    public boolean isConfigured() {
        return StringUtils.hasText(apiKey);
    }

    @Override
    public GeminiReply generate(GeminiRequest request) {
        if (!isConfigured()) {
            throw new InoutException(ErrorCode.AI_NOT_CONFIGURED);
        }
        long deadline = System.nanoTime() + request.timeLimit().toNanos();
        Map<String, Object> body = body(request);

        for (int attempt = 1; ; attempt++) {
            ErrorCode failure = ErrorCode.AI_API_ERROR;
            try {
                return parse(post(body, remaining(deadline)));
            } catch (HttpStatusCodeException e) {
                int status = e.getStatusCode().value();
                log.warn("[AI 에이전트] Gemini {} 응답 ({}/{})", status, attempt, MAX_ATTEMPTS);
                if (status != 503 && status != 429) {
                    throw new InoutException(ErrorCode.AI_API_ERROR, e);
                }
            } catch (RestClientException e) {
                log.warn("[AI 에이전트] Gemini 연결 실패 ({}/{}): {}", attempt, MAX_ATTEMPTS, e.getClass().getSimpleName());
            } catch (UnusableReplyException e) {
                log.warn("[AI 에이전트] 쓸 수 없는 Gemini 답 ({}/{}): {}", attempt, MAX_ATTEMPTS, e.getMessage());
                failure = ErrorCode.AI_INVALID_RESPONSE;
            }

            long leftMs = remaining(deadline).toMillis();
            if (attempt == MAX_ATTEMPTS) {
                throw new InoutException(failure);
            }
            long waitMs = retryBaseWaitMs * attempt;
            if (leftMs <= waitMs) {
                throw new InoutException(ErrorCode.AI_AGENT_TIMEOUT);
            }
            sleep(waitMs);
        }
    }

    private static Duration remaining(long deadline) {
        Duration left = Duration.ofNanos(deadline - System.nanoTime());
        if (left.toMillis() <= 0) {
            throw new InoutException(ErrorCode.AI_AGENT_TIMEOUT);
        }
        return left;
    }

    /** 남은 시간이 부를 때마다 달라 시간 제한도 그때마다 정한다 */
    private String post(Map<String, Object> body, Duration left) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(min(CONNECT_TIMEOUT, left));
        factory.setReadTimeout(min(READ_TIMEOUT, left));
        return RestClient.builder().requestFactory(factory).build().post()
                .uri(baseUrl + model + ":generateContent")
                .header("x-goog-api-key", apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) < 0 ? a : b;
    }

    private static Map<String, Object> body(GeminiRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("systemInstruction", Map.of("parts", List.of(Map.of("text", request.systemPrompt()))));
        body.put("contents", request.contents());
        if (!request.tools().isEmpty()) {
            body.put("tools", List.of(Map.of("functionDeclarations",
                    request.tools().stream().map(RestGeminiAgentClient::declaration).toList())));
        }
        body.put("generationConfig", Map.of("temperature", TEMPERATURE));
        return body;
    }

    private static Map<String, Object> declaration(AgentTool tool) {
        Map<String, Object> declaration = new LinkedHashMap<>();
        declaration.put("name", tool.name());
        declaration.put("description", tool.description());
        if (!tool.parameterSchema().isEmpty()) {   // 입력이 없는 도구는 parameters를 아예 뺀다
            declaration.put("parameters", tool.parameterSchema());
        }
        return declaration;
    }

    private GeminiReply parse(String responseBody) {
        JsonNode root;
        try {
            root = objectMapper.readTree(responseBody == null ? "" : responseBody);
        } catch (JsonProcessingException e) {
            throw new UnusableReplyException("JSON이 아님");
        }
        JsonNode candidate = root.path("candidates").path(0);
        JsonNode content = candidate.path("content");

        StringBuilder text = new StringBuilder();
        List<GeminiReply.FunctionCall> calls = new ArrayList<>();
        for (JsonNode part : content.path("parts")) {
            if (part.has("functionCall")) {
                JsonNode call = part.get("functionCall");
                calls.add(new GeminiReply.FunctionCall(
                        call.hasNonNull("id") ? call.get("id").asText() : null, call.path("name").asText(), call.path("args")));
            } else if (!part.path("thought").asBoolean()) {   // 생각 과정은 사용자에게 보이지 않는다
                text.append(part.path("text").asText());
            }
        }
        if (calls.isEmpty() && text.toString().isBlank()) {
            throw new UnusableReplyException("finishReason=" + candidate.path("finishReason").asText("없음")
                    + ", blockReason=" + root.path("promptFeedback").path("blockReason").asText("없음"));
        }
        return new GeminiReply(content, text.toString().strip(), List.copyOf(calls));
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InoutException(ErrorCode.AI_INTERRUPTED, e);
        }
    }

    /** 막힌 질문, 깨진 도구 호출, 빈 답 */
    private static class UnusableReplyException extends RuntimeException {
        UnusableReplyException(String message) {
            super(message);
        }
    }
}
