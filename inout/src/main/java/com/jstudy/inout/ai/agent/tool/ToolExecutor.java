package com.jstudy.inout.ai.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jstudy.inout.ai.agent.config.AgentProperties;
import com.jstudy.inout.ai.agent.dto.AgentStep;
import com.jstudy.inout.common.exception.InoutException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * AI가 고른 도구를 실제로 부르는 곳. 역할과 입력값을 다시 확인하고, 결과를 AI에 보낼 크기와 모양으로 줄인다.
 * 매장·본인 검사는 도구가 부르는 기존 Service가 한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ToolExecutor {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private final ToolRegistry registry;
    private final ObjectMapper objectMapper;
    private final AgentProperties properties;

    /** 실패해도 예외를 던지지 않는다. AI가 이유를 읽고 다르게 부르거나 사용자에게 알린다 */
    public ToolExecution execute(ToolContext ctx, String toolName, JsonNode args) {
        Optional<AgentTool> found = registry.find(ctx.role(), toolName);
        if (found.isEmpty()) {
            String safeName = String.valueOf(toolName).replaceAll("[^A-Za-z0-9_]", "?");
            log.warn("[AI 에이전트] 역할에 없는 도구 요청을 거절했습니다. userId={} role={} tool={}", ctx.userId(), ctx.role(), safeName);
            return failed(safeName, "사용할 수 없는 기능", 0, "이 사용자가 쓸 수 없는 기능입니다."
                    // AI가 이름을 조금 틀리게 지어 부르는 일이 있다. 이 역할이 쓸 수 있는 이름을 알려 주면 스스로 고친다
                    + " 쓸 수 있는 기능: " + registry.toolsFor(ctx.role()).stream().map(AgentTool::name).collect(Collectors.joining(", ")));
        }

        AgentTool tool = found.get();
        ObjectNode checked = JSON.objectNode();
        long startedAt = System.nanoTime();
        try {
            checked = ToolArguments.check(tool.parameterSchema(), args);
            ToolResult result = tool.execute(ctx, checked);
            ObjectNode data = forModel(result.data());
            long ms = elapsedMs(startedAt);
            logCall(ctx, tool, checked, ms, true);
            return new ToolExecution(data, result.links(), result.draft(), new AgentStep(tool.name(), tool.label(), true, ms));
        } catch (InoutException e) {
            long ms = elapsedMs(startedAt);
            logCall(ctx, tool, checked, ms, false);
            return failed(tool.name(), tool.label(), ms, e.getMessage());
        } catch (Exception e) {
            // 도구 하나가 실패해도 답변은 계속한다. 자세한 원인(SQL 등)은 외부 AI로 보내지 않고 로그에만 남긴다
            long ms = elapsedMs(startedAt);
            logCall(ctx, tool, checked, ms, false);
            log.error("[AI 에이전트] 도구 실행 중 오류. tool={}", tool.name(), e);
            return failed(tool.name(), tool.label(), ms, "정보를 가져오지 못했습니다.");
        }
    }

    private static ToolExecution failed(String name, String label, long ms, String reason) {
        ObjectNode data = JSON.objectNode().put("error", PersonalDataMask.mask(reason));
        return new ToolExecution(data, List.of(), null, new AgentStep(name, label, false, ms));
    }

    /** Gemini의 도구 결과는 객체여야 한다. 목록이면 items로 감싼다 */
    private ObjectNode forModel(Object data) {
        JsonNode tree = objectMapper.valueToTree(data);
        if (!tree.isObject()) {
            tree = JSON.objectNode().set(tree.isArray() ? "items" : "result", tree);
        }
        return (ObjectNode) shrink(tree);
    }

    /** 목록은 최대 행 수까지만 남기고, 글에 섞인 전화번호·이메일을 가린다 */
    private JsonNode shrink(JsonNode node) {
        if (node.isTextual()) {
            return JSON.textNode(PersonalDataMask.mask(node.textValue()));
        }
        int maxRows = properties.toolResultMaxRows();
        if (node.isArray()) {
            ArrayNode rows = JSON.arrayNode();
            for (int i = 0; i < Math.min(node.size(), maxRows); i++) {
                rows.add(shrink(node.get(i)));
            }
            return rows;
        }
        if (node.isObject()) {
            ObjectNode object = JSON.objectNode();
            for (Map.Entry<String, JsonNode> field : node.properties()) {
                object.set(field.getKey(), shrink(field.getValue()));
                if (field.getValue().isArray() && field.getValue().size() > maxRows) {
                    // 전체 건수가 없으면 AI가 잘린 20건을 전부로 알고 "총 20건"이라고 답한다
                    object.put(field.getKey() + "TotalCount", field.getValue().size());
                }
            }
            return object;
        }
        return node;
    }

    private static void logCall(ToolContext ctx, AgentTool tool, JsonNode args, long ms, boolean ok) {
        log.info("[AI 에이전트] userId={} role={} tool={} args={} ms={} ok={}",
                ctx.userId(), ctx.role(), tool.name(), withoutText(args), ms, ok);
    }

    /** 글자는 사용자가 쓴 내용일 수 있어 길이만 남긴다 */
    static JsonNode withoutText(JsonNode node) {
        if (node.isTextual()) {
            return JSON.textNode("(글자 " + node.textValue().length() + "자)");
        }
        if (node.isArray()) {
            ArrayNode copy = JSON.arrayNode();
            node.forEach(item -> copy.add(withoutText(item)));
            return copy;
        }
        if (node.isObject()) {
            ObjectNode copy = JSON.objectNode();
            node.properties().forEach(field -> copy.set(field.getKey(), withoutText(field.getValue())));
            return copy;
        }
        return node;
    }

    private static long elapsedMs(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }
}
