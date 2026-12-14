package com.jstudy.inout.ai.agent.tool;

import static com.jstudy.inout.ai.agent.tool.AgentRole.EMPLOYEE;
import static com.jstudy.inout.ai.agent.tool.AgentRole.OWNER;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstudy.inout.ai.agent.config.AgentProperties;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ToolExecutorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final ToolContext OWNER_CTX = new ToolContext(7L, OWNER, 1L, "연남점", "/owner/orders", Map.of());

    private static final Map<String, Object> SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of(
                    "orderId", Map.of("type", "integer", "minimum", 1),
                    "status", Map.of("type", "string", "enum", List.of("REQUESTED", "ORDERED")),
                    "items", Map.of("type", "array", "maxItems", 2, "items", Map.of(
                            "type", "object", "required", List.of("itemId"),
                            "properties", Map.of("itemId", Map.of("type", "integer"))))),
            "required", List.of("orderId"));

    private final AtomicReference<JsonNode> received = new AtomicReference<>();

    private ToolExecutor executor(BiFunction<ToolContext, JsonNode, Object> work, Map<String, Object> schema) {
        ToolRegistry registry = new ToolRegistry(List.of(new FakeTool("getOrder", Set.of(OWNER), schema, (ctx, args) -> {
            received.set(args);
            return work.apply(ctx, args);
        })));
        return new ToolExecutor(registry, MAPPER, new AgentProperties(true, 8, 12, 45, 20, 30, 30));
    }

    private ToolExecution run(Object data) {
        return executor((ctx, args) -> data, Map.of()).execute(OWNER_CTX, "getOrder", null);
    }

    private static JsonNode json(String text) throws Exception {
        return MAPPER.readTree(text);
    }

    @Test
    @DisplayName("역할에 없는 도구는 실행하지 않고 거절한다")
    void rejectsToolOfOtherRole() {
        ToolContext employee = new ToolContext(8L, EMPLOYEE, 1L, "연남점", null, Map.of());

        ToolExecution result = executor((ctx, args) -> Map.of("secret", 1), Map.of()).execute(employee, "getOrder", null);

        assertThat(received.get()).isNull();
        assertThat(result.step().ok()).isFalse();
        assertThat(result.data().has("secret")).isFalse();
        assertThat(result.data().path("error").asText()).isNotBlank().doesNotContain("getOrder");
    }

    @Test
    @DisplayName("이름을 틀리게 지어 부르면 그 역할이 쓸 수 있는 이름을 알려 줘 AI가 스스로 고치게 한다")
    void tellsAvailableNames() {
        ToolExecution result = executor((ctx, args) -> Map.of(), Map.of()).execute(OWNER_CTX, "getStoreOrder", null);

        assertThat(result.step().ok()).isFalse();
        assertThat(result.data().path("error").asText()).contains("getOrder");
    }

    @Test
    @DisplayName("AI가 storeId를 끼워 넣어도 도구에 전달되지 않는다 (목록 안쪽도)")
    void dropsUndeclaredArguments() throws Exception {
        ToolExecution result = executor((ctx, args) -> Map.of("store", ctx.storeId()), SCHEMA).execute(OWNER_CTX, "getOrder",
                json("{\"orderId\": 431.0, \"storeId\": 99, \"items\": [{\"itemId\": 5, \"storeId\": 99}]}"));

        assertThat(received.get().path("orderId").asLong()).isEqualTo(431);
        assertThat(received.get().toString()).doesNotContain("storeId", "99").contains("\"itemId\":5");
        assertThat(result.data().path("store").asLong()).isEqualTo(1L);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "[]", "{\"orderId\": null}", "{\"orderId\": \"431\"}", "{\"orderId\": 1.5}", "{\"orderId\": 0}",
            "{\"orderId\": 1, \"status\": \"PAID\"}", "{\"orderId\": 1, \"items\": [{}]}",
            "{\"orderId\": 1, \"items\": [{\"itemId\":1},{\"itemId\":2},{\"itemId\":3}]}"})
    @DisplayName("모양이 틀린 입력값은 도구를 부르기 전에 거절하고, 무엇이 틀렸는지 AI에 알려 준다")
    void rejectsWrongArguments(String args) throws Exception {
        ToolExecution result = executor((ctx, a) -> Map.of(), SCHEMA).execute(OWNER_CTX, "getOrder", json(args));

        assertThat(received.get()).isNull();
        assertThat(result.step().ok()).isFalse();
        assertThat(result.data().path("error").asText()).isNotBlank();
    }

    @Test
    @DisplayName("목록은 20행까지만 보내고 전체 건수를 함께 알려 준다 (안쪽 목록도)")
    void limitsRows() {
        List<Integer> rows = IntStream.range(0, 45).boxed().toList();

        ToolExecution list = run(rows);
        assertThat(list.data().path("items")).hasSize(20);
        assertThat(list.data().path("itemsTotalCount").asInt()).isEqualTo(45);

        ToolExecution nested = run(Map.of("orders", Map.of("content", rows), "few", List.of(1, 2)));
        assertThat(nested.data().path("orders").path("content")).hasSize(20);
        assertThat(nested.data().path("orders").path("contentTotalCount").asInt()).isEqualTo(45);
        assertThat(nested.data().has("fewTotalCount")).isFalse();
    }

    @Test
    @DisplayName("도구 결과에 섞인 전화번호·이메일은 가리고, 날짜·운송장·금액은 그대로 둔다")
    void masksPersonalData() {
        JsonNode data = run(Map.of(
                "userContent", "제 번호는 010-1234-5678, 01098765432 이고 02-123-4567, a.b+c@mail.co.kr 로 주세요",
                "safe", "2026-12-12 561234567890 312,000원 발주 #431")).data();

        assertThat(data.path("userContent").asText()).doesNotContain("1234", "9876", "4567", "@").contains("가림");
        assertThat(data.path("safe").asText()).isEqualTo("2026-12-12 561234567890 312,000원 발주 #431");
    }

    @Test
    @DisplayName("업무 예외는 문구만, 그 밖의 오류는 내용을 숨겨 AI에 알린다")
    void hidesInternalErrors() {
        ToolExecution business = executor((ctx, args) -> {
            throw new InoutException(ErrorCode.CROSS_STORE_FORBIDDEN);
        }, Map.of()).execute(OWNER_CTX, "getOrder", null);
        ToolExecution internal = executor((ctx, args) -> {
            throw new IllegalStateException("select * from users");
        }, Map.of()).execute(OWNER_CTX, "getOrder", null);

        assertThat(business.data().path("error").asText()).isEqualTo(ErrorCode.CROSS_STORE_FORBIDDEN.getMessage());
        assertThat(internal.data().toString()).doesNotContain("select", "IllegalState");
        assertThat(internal.step().ok()).isFalse();
    }

    @Test
    @DisplayName("로그에는 사용자가 쓴 글 대신 길이만 남는다")
    void logKeepsOnlyTextLength() throws Exception {
        assertThat(ToolExecutor.withoutText(json("{\"orderId\": 431, \"items\": [{\"reason\": \"비밀 이야기\"}]}")).toString())
                .contains("431", "6자").doesNotContain("비밀");
    }
}
