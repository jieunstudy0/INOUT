package com.jstudy.inout.ai.agent.tool;

import java.util.Map;
import java.util.Set;

/** 조회만 하는 도구 */
public abstract class ReadTool extends BaseTool {

    /** 목록 도구가 한 번에 읽는 건수 */
    protected static final int ROWS = 20;

    protected ReadTool(String name, String label, Set<AgentRole> roles, Map<String, Object> schema, String description) {
        super(ToolTier.READ, name, label, roles, schema, description);
    }
}
