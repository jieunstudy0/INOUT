package com.jstudy.inout.ai.agent.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.AgentTool;
import com.jstudy.inout.ai.agent.tool.FakeTool;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 실제 Gemini 대신 이 컴퓨터에 띄운 작은 서버가 정해 둔 답을 차례로 준다 */
class RestGeminiAgentClientTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String ANSWER = "{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"text\":\"안녕하세요\"}]},\"finishReason\":\"STOP\"}]}";

    private record Canned(int status, String body, long delayMs) {
    }

    private final Deque<Canned> answers = new ArrayDeque<>();
    private final List<JsonNode> requests = new ArrayList<>();
    private String lastKeyHeader;
    private String lastUri;
    private HttpServer server;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            Canned canned;
            synchronized (this) {
                requests.add(MAPPER.readTree(exchange.getRequestBody()));
                lastKeyHeader = exchange.getRequestHeaders().getFirst("x-goog-api-key");
                lastUri = exchange.getRequestURI().toString();
                canned = answers.poll();
            }
            try {
                Thread.sleep(canned.delayMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] body = canned.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
            exchange.sendResponseHeaders(canned.status(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private void willAnswer(int status, String body) {
        answers.add(new Canned(status, body, 0));
    }

    private RestGeminiAgentClient client(String key, long retryWaitMs) {
        return new RestGeminiAgentClient(MAPPER, key, "gemini-test",
                "http://127.0.0.1:" + server.getAddress().getPort() + "/models/", retryWaitMs);
    }

    private static GeminiRequest question(Duration limit, AgentTool... tools) throws Exception {
        return new GeminiRequest("점주 어시스턴트입니다.",
                List.of(MAPPER.readTree("{\"role\":\"user\",\"parts\":[{\"text\":\"재고 알려줘\"}]}")), List.of(tools), limit);
    }

    private GeminiReply ask(AgentTool... tools) throws Exception {
        return client("test-key", 1).generate(question(Duration.ofSeconds(10), tools));
    }

    private void assertFails(ErrorCode code, long retryWaitMs, Duration limit) {
        assertThatThrownBy(() -> client("test-key", retryWaitMs).generate(question(limit)))
                .isInstanceOfSatisfying(InoutException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    @Test
    @DisplayName("질문·도구 목록을 Gemini 모양으로 보낸다. 키는 주소가 아니라 헤더에 넣고, 입력 없는 도구는 parameters를 뺀다")
    void sendsRequestShape() throws Exception {
        willAnswer(200, ANSWER);
        Map<String, Object> schema = Map.of("type", "object", "properties", Map.of("keyword", Map.of("type", "string")));

        GeminiReply reply = ask(FakeTool.of("getDashboard", AgentRole.OWNER),
                new FakeTool("getStoreStocks", Set.of(AgentRole.OWNER), schema, (c, a) -> null));

        assertThat(reply.text()).isEqualTo("안녕하세요");
        assertThat(reply.functionCalls()).isEmpty();
        JsonNode sent = requests.get(0);
        assertThat(sent.at("/systemInstruction/parts/0/text").asText()).isEqualTo("점주 어시스턴트입니다.");
        assertThat(sent.at("/contents/0/parts/0/text").asText()).isEqualTo("재고 알려줘");
        assertThat(sent.at("/tools/0/functionDeclarations/0").has("parameters")).isFalse();
        assertThat(sent.at("/tools/0/functionDeclarations/1/parameters/properties/keyword/type").asText()).isEqualTo("string");
        assertThat(lastKeyHeader).isEqualTo("test-key");
        assertThat(lastUri).isEqualTo("/models/gemini-test:generateContent");
    }

    @Test
    @DisplayName("한 번에 온 여러 도구 호출을 번호와 함께 읽고, 받은 content는 고치지 않는다")
    void readsFunctionCalls() throws Exception {
        String content = "{\"role\":\"model\",\"parts\":[{\"thought\":true,\"text\":\"속으로 생각\"},"
                + "{\"functionCall\":{\"name\":\"getDashboard\",\"args\":{},\"id\":\"call_1\"},\"thoughtSignature\":\"SIGN\"},"
                + "{\"functionCall\":{\"name\":\"getStoreStocks\",\"args\":{\"limit\":5}}}]}";
        willAnswer(200, "{\"candidates\":[{\"content\":" + content + "}]}");

        GeminiReply reply = ask();

        assertThat(reply.functionCalls()).extracting(GeminiReply.FunctionCall::name).containsExactly("getDashboard", "getStoreStocks");
        assertThat(reply.functionCalls()).extracting(GeminiReply.FunctionCall::id).containsExactly("call_1", null);
        assertThat(reply.functionCalls().get(1).args().path("limit").asInt()).isEqualTo(5);
        assertThat(reply.text()).isEmpty();
        assertThat(reply.modelContent()).isEqualTo(MAPPER.readTree(content));
    }

    @Test
    @DisplayName("503·429는 한 번 더 시도하고, 두 번 다 실패하면 AI_API_ERROR")
    void retriesBusyServer() throws Exception {
        willAnswer(503, "{}");
        willAnswer(200, ANSWER);
        assertThat(ask().text()).isEqualTo("안녕하세요");

        requests.clear();
        willAnswer(429, "{}");
        willAnswer(503, "{}");
        assertFails(ErrorCode.AI_API_ERROR, 1, Duration.ofSeconds(10));
        assertThat(requests).hasSize(2);
    }

    @Test
    @DisplayName("요청이 잘못됐다는 400은 다시 시도하지 않는다")
    void doesNotRetryBadRequest() {
        willAnswer(400, "{}");
        assertFails(ErrorCode.AI_API_ERROR, 1, Duration.ofSeconds(10));
        assertThat(requests).hasSize(1);
    }

    @Test
    @DisplayName("깨진 도구 호출·막힌 질문처럼 쓸 수 없는 답은 한 번 더 묻고, 그래도 안 되면 AI_INVALID_RESPONSE")
    void retriesUnusableReply() throws Exception {
        willAnswer(200, "{\"candidates\":[{\"finishReason\":\"MALFORMED_FUNCTION_CALL\"}]}");
        willAnswer(200, ANSWER);
        assertThat(ask().text()).isEqualTo("안녕하세요");

        willAnswer(200, "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}");
        willAnswer(200, "이것은 JSON이 아님");
        assertFails(ErrorCode.AI_INVALID_RESPONSE, 1, Duration.ofSeconds(10));
    }

    @Test
    @DisplayName("답이 늦으면 남은 시간까지만 기다리고 AI_AGENT_TIMEOUT으로 끝낸다")
    void stopsAtTimeLimit() {
        answers.add(new Canned(200, ANSWER, 3_000));
        long startedAt = System.nanoTime();

        assertFails(ErrorCode.AI_AGENT_TIMEOUT, 1, Duration.ofMillis(300));

        assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofSeconds(2));
    }

    @Test
    @DisplayName("다시 시도하려고 기다릴 시간이 남지 않았으면 기다리지 않고 끝낸다")
    void doesNotWaitPastTimeLimit() {
        willAnswer(503, "{}");
        assertFails(ErrorCode.AI_AGENT_TIMEOUT, 60_000, Duration.ofSeconds(5));
        assertThat(requests).hasSize(1);
    }

    @Test
    @DisplayName("키가 없으면 부르지 않고 AI_NOT_CONFIGURED")
    void requiresKey() {
        assertThat(client("", 1).isConfigured()).isFalse();
        assertThatThrownBy(() -> client("", 1).generate(question(Duration.ofSeconds(1))))
                .isInstanceOfSatisfying(InoutException.class, e -> assertThat(e.getCode()).isEqualTo(ErrorCode.AI_NOT_CONFIGURED));
        assertThat(requests).isEmpty();
    }
}
