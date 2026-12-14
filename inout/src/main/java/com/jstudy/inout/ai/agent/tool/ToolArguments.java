package com.jstudy.inout.ai.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.util.Collection;
import java.util.Map;

/**
 * AI가 보낸 입력값을 도구의 parameterSchema와 맞춰 본다.
 * 적어 두지 않은 이름(storeId 등)은 버리고, 모양이 틀리면 거절한다. 문구는 AI가 읽고 고쳐 부르는 데 쓴다.
 * 쓰는 규칙은 type·properties·required·items·enum·minimum·maximum·maxItems·maxLength 뿐이다.
 */
final class ToolArguments {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private ToolArguments() {
    }

    static ObjectNode check(Map<String, Object> schema, JsonNode args) {
        if (args == null || args.isNull() || args.isMissingNode()) {
            return object(schema, JSON.objectNode(), "입력값");
        }
        return object(schema, args, "입력값");
    }

    private static ObjectNode object(Map<?, ?> schema, JsonNode value, String name) {
        if (!value.isObject()) {
            throw invalid(name, "객체여야 합니다");
        }
        ObjectNode checked = JSON.objectNode();
        if (schema.get("properties") instanceof Map<?, ?> properties) {
            for (Map.Entry<?, ?> property : properties.entrySet()) {
                String key = String.valueOf(property.getKey());
                JsonNode given = value.get(key);
                if (given != null && !given.isNull()) {
                    checked.set(key, value((Map<?, ?>) property.getValue(), given, key));
                }
            }
        }
        if (schema.get("required") instanceof Collection<?> required) {
            for (Object key : required) {
                if (!checked.has(String.valueOf(key))) {
                    throw invalid(String.valueOf(key), "꼭 있어야 합니다");
                }
            }
        }
        return checked;
    }

    private static JsonNode value(Map<?, ?> schema, JsonNode value, String name) {
        String type = String.valueOf(schema.get("type")).toLowerCase();
        return switch (type) {
            case "object" -> object(schema, value, name);
            case "array" -> array(schema, value, name);
            case "string" -> string(schema, value, name);
            case "integer" -> integer(schema, value, name);
            case "number" -> {
                if (!value.isNumber()) {
                    throw invalid(name, "숫자여야 합니다");
                }
                range(schema, value.doubleValue(), name);
                yield value;
            }
            case "boolean" -> {
                if (!value.isBoolean()) {
                    throw invalid(name, "true 또는 false여야 합니다");
                }
                yield value;
            }
            default -> throw new IllegalStateException("AI 도구 입력값의 종류를 알 수 없습니다: " + name + " " + type);
        };
    }

    private static ArrayNode array(Map<?, ?> schema, JsonNode value, String name) {
        if (!value.isArray()) {
            throw invalid(name, "목록이어야 합니다");
        }
        if (schema.get("maxItems") instanceof Number max && value.size() > max.intValue()) {
            throw invalid(name, max + "개까지만 보낼 수 있습니다");
        }
        ArrayNode checked = JSON.arrayNode();
        for (JsonNode item : value) {
            checked.add(value((Map<?, ?>) schema.get("items"), item, name));
        }
        return checked;
    }

    private static JsonNode string(Map<?, ?> schema, JsonNode value, String name) {
        if (!value.isTextual()) {
            throw invalid(name, "글자여야 합니다");
        }
        if (schema.get("enum") instanceof Collection<?> allowed && !allowed.contains(value.textValue())) {
            throw invalid(name, allowed + " 중 하나여야 합니다");
        }
        if (schema.get("maxLength") instanceof Number max && value.textValue().length() > max.intValue()) {
            throw invalid(name, max + "자까지만 쓸 수 있습니다");
        }
        return value;
    }

    /** AI는 정수도 431.0처럼 보낼 수 있어 소수점 아래가 없으면 받는다 */
    private static JsonNode integer(Map<?, ?> schema, JsonNode value, String name) {
        if (!value.isNumber() || !value.canConvertToExactIntegral() || !value.canConvertToLong()) {
            throw invalid(name, "정수여야 합니다");
        }
        range(schema, value.doubleValue(), name);
        return JSON.numberNode(value.longValue());
    }

    private static void range(Map<?, ?> schema, double value, String name) {
        if (schema.get("minimum") instanceof Number min && value < min.doubleValue()) {
            throw invalid(name, min + " 이상이어야 합니다");
        }
        if (schema.get("maximum") instanceof Number max && value > max.doubleValue()) {
            throw invalid(name, max + " 이하여야 합니다");
        }
    }

    private static InoutException invalid(String name, String rule) {
        return new InoutException(ErrorCode.VALIDATION_ERROR, name + ": " + rule + ".");
    }
}
