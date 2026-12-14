package com.jstudy.inout.ai.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.NavLink;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 초안만 만드는 도구. 결제·신청·등록은 사람이 기존 화면에서 한다.
 * 저장하지 않고 입력 화면만 채우는 도구는 버튼의 state에 {@code prefill}을 담는다.
 */
public abstract class DraftTool extends BaseTool {

    protected DraftTool(String name, String label, Set<AgentRole> roles, Map<String, Object> schema, String description) {
        super(ToolTier.DRAFT, name, label, roles, schema, description);
    }

    protected static ToolResult drafted(DraftType type, Object data, String summary, NavLink reviewLink) {
        return new ToolResult(data, List.of(), new DraftInfo(type, summary, reviewLink));
    }

    /** 화면에 넘길 값. 값이 없는 칸은 뺀다 (화면이 원래의 빈칸을 쓴다) */
    protected static Map<String, Object> prefill(Object... namesAndValues) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            if (namesAndValues[i + 1] != null) {
                values.put((String) namesAndValues[i], namesAndValues[i + 1]);
            }
        }
        return Map.of("prefill", values);
    }

    /** 없으면 null */
    protected static LocalDate date(JsonNode args, String name) {
        String value = text(args, name);
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeException e) {
            throw invalid(name + ": 2026-01-31 모양의 날짜여야 합니다.");
        }
    }

    /** 꼭 있어야 하는 글. 빈칸만 있어도 거절한다 */
    protected static String requiredText(JsonNode args, String name) {
        String value = text(args, name);
        if (value == null) {
            throw invalid(name + ": 꼭 있어야 합니다.");
        }
        return value;
    }

    protected static InoutException invalid(String message) {
        return new InoutException(ErrorCode.VALIDATION_ERROR, message);
    }
}
