package com.jstudy.inout.ai.agent.tool;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 역할별 도구 목록. 잘못 만든 도구는 서버가 켜질 때 바로 드러나게 한다.
 * 같은 이름이라도 역할이 겹치지 않으면 된다 (점주와 본사의 getInquiries는 보는 문의가 달라 따로 만든다).
 */
@Component
public class ToolRegistry {

    /** AI가 정하면 안 되는 값. 로그인 정보에서만 가져온다 */
    private static final Set<String> FORBIDDEN_PARAMETERS = Set.of("storeid", "userid");

    private final List<AgentTool> tools;

    @Autowired
    ToolRegistry(ObjectProvider<AgentTool> tools) {
        this(tools.orderedStream().toList());
    }

    public ToolRegistry(List<AgentTool> tools) {
        this.tools = List.copyOf(tools);
        for (AgentTool tool : this.tools) {
            rejectForbiddenParameters(tool.name(), tool.parameterSchema());
        }
        for (AgentRole role : AgentRole.values()) {
            Set<String> names = new HashSet<>();
            for (AgentTool tool : toolsFor(role)) {
                if (!names.add(tool.name())) {
                    throw new IllegalStateException("AI 도구 이름이 겹칩니다: " + role + " " + tool.name());
                }
            }
        }
    }

    public List<AgentTool> toolsFor(AgentRole role) {
        return tools.stream().filter(t -> t.roles().contains(role)).toList();
    }

    /** 그 역할에게 준 도구일 때만 찾는다 */
    public Optional<AgentTool> find(AgentRole role, String name) {
        return toolsFor(role).stream().filter(t -> t.name().equals(name)).findFirst();
    }

    /** 품목 목록처럼 안쪽에 숨은 이름까지 찾는다 */
    private static void rejectForbiddenParameters(String toolName, Object schema) {
        if (schema instanceof Map<?, ?> map) {
            if (map.get("properties") instanceof Map<?, ?> properties) {
                for (Object name : properties.keySet()) {
                    if (FORBIDDEN_PARAMETERS.contains(String.valueOf(name).replace("_", "").toLowerCase())) {
                        throw new IllegalStateException("AI 도구는 " + name + "를 입력으로 받을 수 없습니다: " + toolName);
                    }
                }
            }
            map.values().forEach(value -> rejectForbiddenParameters(toolName, value));
        } else if (schema instanceof Collection<?> values) {
            values.forEach(value -> rejectForbiddenParameters(toolName, value));
        }
    }
}
