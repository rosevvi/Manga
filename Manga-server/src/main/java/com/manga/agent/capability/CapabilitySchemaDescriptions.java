package com.manga.agent.capability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** 将随应用发布的 Schema 说明与 Redis 保存的参数约束分开处理。 */
final class CapabilitySchemaDescriptions {

    private static final String DESCRIPTION = "description";
    private static final List<String> NESTED_SCHEMAS = List.of("items", "not", "allOf", "anyOf", "oneOf");

    private CapabilitySchemaDescriptions() {
    }

    /** 提取说明及其 JSON Pointer，能力注册后只需保留这些文字。 */
    static Map<String, String> extract(JsonNode schema) {
        Map<String, String> descriptions = new HashMap<>();
        visitSchemas(schema, "", (node, path) -> {
            JsonNode description = node.path(DESCRIPTION);
            if (description.isTextual()) {
                descriptions.put(path, description.textValue());
            }
        });
        return Map.copyOf(descriptions);
    }

    /** 移除 Schema 注解，保留名为 description 的业务参数。 */
    static JsonNode contract(JsonNode schema) {
        JsonNode contract = schema.deepCopy();
        visitSchemas(contract, "", (node, path) -> node.remove(DESCRIPTION));
        return contract;
    }

    /** 将随包说明补到模型和管理接口返回的 Schema 上。 */
    static JsonNode describe(JsonNode schema, Map<String, String> descriptions) {
        JsonNode result = contract(schema);
        descriptions.forEach((path, text) -> {
            if (result.at(path) instanceof ObjectNode node) {
                node.put(DESCRIPTION, text);
            }
        });
        return result;
    }

    private static void visitSchemas(JsonNode schema, String path, BiConsumer<ObjectNode, String> visitor) {
        if (schema.isArray()) {
            for (int index = 0; index < schema.size(); index++) {
                visitSchemas(schema.get(index), path + "/" + index, visitor);
            }
        } else if (schema instanceof ObjectNode node) {
            visitor.accept(node, path);
            for (var field : node.path("properties").properties()) {
                String fieldName = field.getKey().replace("~", "~0").replace("/", "~1");
                visitSchemas(field.getValue(), path + "/properties/" + fieldName, visitor);
            }
            for (String key : NESTED_SCHEMAS) {
                JsonNode child = node.path(key);
                if (!child.isMissingNode()) {
                    visitSchemas(child, path + "/" + key, visitor);
                }
            }
        }
    }
}
