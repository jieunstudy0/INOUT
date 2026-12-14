package com.jstudy.inout.ai.agent.tool;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 도구 입력값의 모양을 짧게 적는 도우미. {@link ToolArguments}가 검사할 수 있는 규칙만 쓴다 */
public final class ToolSchema {

    private ToolSchema() {
    }

    /** 이름과 모양을 번갈아 적는다: object("keyword", text(…), "lowStockOnly", flag(…)) */
    public static Map<String, Object> object(Object... namesAndTypes) {
        Map<String, Object> properties = new LinkedHashMap<>();
        for (int i = 0; i < namesAndTypes.length; i += 2) {
            properties.put((String) namesAndTypes[i], namesAndTypes[i + 1]);
        }
        return Map.of("type", "object", "properties", properties);
    }

    public static Map<String, Object> required(Map<String, Object> object, String... names) {
        Map<String, Object> copy = new LinkedHashMap<>(object);
        copy.put("required", List.of(names));
        return copy;
    }

    public static Map<String, Object> flag(String description) {
        return Map.of("type", "boolean", "description", description);
    }

    public static Map<String, Object> text(String description, int maxLength) {
        return Map.of("type", "string", "description", description, "maxLength", maxLength);
    }

    public static Map<String, Object> id(String description) {
        return Map.of("type", "integer", "description", description, "minimum", 1);
    }

    public static Map<String, Object> number(String description, int minimum, int maximum) {
        return Map.of("type", "integer", "description", description, "minimum", minimum, "maximum", maximum);
    }

    public static Map<String, Object> oneOf(String description, List<String> values) {
        return Map.of("type", "string", "description", description, "enum", values);
    }

    /** 품목처럼 여러 개를 받는 값. item은 하나의 모양 */
    public static Map<String, Object> list(String description, Map<String, Object> item, int maxItems) {
        return Map.of("type", "array", "description", description, "items", item, "maxItems", maxItems);
    }
}
