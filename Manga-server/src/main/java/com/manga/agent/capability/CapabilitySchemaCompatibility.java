package com.manga.agent.capability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Map;
import java.util.Set;

/** 校验热更新是否仍在随包工具的参数契约范围内。 */
final class CapabilitySchemaCompatibility {

    private static final Map<String, String> BOUNDS = Map.of(
            "minimum", "maximum", "minLength", "maxLength", "minItems", "maxItems", "minProperties", "maxProperties");
    private static final Set<String> ANNOTATIONS = Set.of("title", "description", "examples");
    private static final Set<String> NESTED_SCHEMA_KEYWORDS = Set.of("enum", "properties", "items");

    private CapabilitySchemaCompatibility() {
    }

    /** 支持字段说明、内置枚举的子集和更严格的数值、长度或数量限制。 */
    static boolean supports(JsonNode bundled, JsonNode proposed) {
        if (!bundled.isObject() || !proposed.isObject()) {
            return bundled.equals(proposed);
        }
        return structure(bundled).equals(structure(proposed))
                && supportsBounds(bundled, proposed)
                && supportsEnum(bundled.path("enum"), proposed.path("enum"))
                && supportsProperties(bundled.path("properties"), proposed.path("properties"))
                && supports(bundled.path("items"), proposed.path("items"));
    }

    private static ObjectNode structure(JsonNode schema) {
        ObjectNode structure = JsonNodeFactory.instance.objectNode();
        for (var entry : schema.properties()) {
            String key = entry.getKey();
            if (!ANNOTATIONS.contains(key) && !BOUNDS.containsKey(key) && !BOUNDS.containsValue(key)
                    && !NESTED_SCHEMA_KEYWORDS.contains(key)) {
                structure.set(key, entry.getValue());
            }
        }
        return structure;
    }

    private static boolean supportsProperties(JsonNode bundled, JsonNode proposed) {
        if (!bundled.isObject() || !proposed.isObject()) {
            return bundled.equals(proposed);
        }
        if (bundled.size() != proposed.size()) {
            return false;
        }
        for (var field : bundled.properties()) {
            if (!supports(field.getValue(), proposed.path(field.getKey()))) {
                return false;
            }
        }
        return true;
    }

    private static boolean supportsEnum(JsonNode bundled, JsonNode proposed) {
        if (!bundled.isArray() || !proposed.isArray()) {
            return bundled.equals(proposed);
        }
        var values = bundled.valueStream().toList();
        return proposed.valueStream().allMatch(values::contains);
    }

    private static boolean supportsBounds(JsonNode bundled, JsonNode proposed) {
        for (var bound : BOUNDS.entrySet()) {
            JsonNode beforeMin = bundled.path(bound.getKey());
            JsonNode beforeMax = bundled.path(bound.getValue());
            JsonNode afterMin = proposed.path(bound.getKey());
            JsonNode afterMax = proposed.path(bound.getValue());
            if ((beforeMin.isNumber() && (!afterMin.isNumber() || compare(afterMin, beforeMin) < 0))
                    || (beforeMax.isNumber() && (!afterMax.isNumber() || compare(afterMax, beforeMax) > 0))
                    || (afterMin.isNumber() && afterMax.isNumber() && compare(afterMin, afterMax) > 0)) {
                return false;
            }
        }
        return true;
    }

    private static int compare(JsonNode left, JsonNode right) {
        return left.decimalValue().compareTo(right.decimalValue());
    }
}
