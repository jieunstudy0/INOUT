package com.jstudy.inout.ai.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

/** 테스트용 도구 */
public record FakeTool(String name, Set<AgentRole> roles, Map<String, Object> parameterSchema,
                       BiFunction<ToolContext, JsonNode, Object> work) implements AgentTool {

    public static FakeTool of(String name, AgentRole... roles) {
        return new FakeTool(name, Set.of(roles), Map.of(), (ctx, args) -> Map.of("ok", true));
    }

    @Override
    public String label() {
        return name + " 이름";
    }

    @Override
    public String description() {
        return name + " 설명";
    }

    @Override
    public ToolTier tier() {
        return ToolTier.READ;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        return ToolResult.of(work.apply(ctx, args), List.of());
    }
}
