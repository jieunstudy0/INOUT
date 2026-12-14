package com.jstudy.inout.ai.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 도구의 공통 부분. 이름과 설명은 생성자에 적고, execute만 구현한다. {@link ReadTool}이나 {@link DraftTool}을 이어받아 쓴다 */
abstract class BaseTool implements AgentTool {

    private final ToolTier tier;
    private final String name;
    private final String label;
    private final Set<AgentRole> roles;
    private final Map<String, Object> schema;
    private final String description;

    BaseTool(ToolTier tier, String name, String label, Set<AgentRole> roles, Map<String, Object> schema, String description) {
        this.tier = tier;
        this.name = name;
        this.label = label;
        this.roles = roles;
        this.schema = schema;
        this.description = description;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String label() {
        return label;
    }

    @Override
    public String description() {
        return description;
    }

    @Override
    public Map<String, Object> parameterSchema() {
        return schema;
    }

    @Override
    public Set<AgentRole> roles() {
        return roles;
    }

    @Override
    public ToolTier tier() {
        return tier;
    }

    /** 없거나 빈 글자면 null */
    protected static String text(JsonNode args, String name) {
        String value = args.path(name).asText().strip();
        return value.isEmpty() ? null : value;
    }

    /** 없으면 null. 목록에 있는 값인지는 ToolArguments가 이미 확인했다 */
    protected static <E extends Enum<E>> E oneOf(JsonNode args, String name, Class<E> type) {
        return args.has(name) ? Enum.valueOf(type, args.path(name).asText()) : null;
    }

    protected static List<String> names(Enum<?>... values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }
}
