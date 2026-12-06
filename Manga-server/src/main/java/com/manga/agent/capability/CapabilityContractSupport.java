package com.manga.agent.capability;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.manga.agent.blueprint.CapabilityManifest;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeRuntimeMessages;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * 构建规范化 Capability Schema 与输入校验结果。
 */
public final class CapabilityContractSupport {

    public static final String CHAPTER_ID_FIELD = "chapterId";

    private CapabilityContractSupport() {
    }

    /** 从 classpath 版本化资源读取工具 Schema。 */
    private static String readResource(String resourceName) {
        try {
            return new ClassPathResource("agent/capabilities/" + resourceName)
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException(
                    CreativeRuntimeMessages.CAPABILITY_SCHEMA_UNAVAILABLE_TEMPLATE.formatted(resourceName), exception);
        }
    }

    /** 计算约束的指纹，工具 Bean 只保留资源引用和字段说明。 */
    public static CapabilityDescriptor readOnlyResourceDescriptor(
            ObjectMapper mapper, CapabilityName name, String description, long implementationVersion) {
        String resource = name.code().replace('_', '-') + "-v" + implementationVersion + ".json";
        JsonNode schema = parseSchema(mapper, readResource(resource));
        String fingerprint = sha256(schemaJson(mapper, CapabilitySchemaDescriptions.contract(schema)));
        return new CapabilityDescriptor(name, description,
                () -> CapabilitySchemaDescriptions.contract(parseSchema(mapper, readResource(resource))),
                fingerprint, true, true, AgentPermissionPolicy.READ_ONLY, implementationVersion,
                CapabilitySchemaDescriptions.extract(schema));
    }

    /** 从 JSON Schema 构建只读能力描述并计算稳定指纹。 */
    public static CapabilityDescriptor readOnlyDescriptor(
            ObjectMapper objectMapper,
            CapabilityName name,
            String description,
            String schemaJson,
            long implementationVersion) {
        JsonNode schema = parseSchema(objectMapper, schemaJson);
        return new CapabilityDescriptor(name, description, schema, sha256(schemaJson(objectMapper, schema)),
                true, true, AgentPermissionPolicy.READ_ONLY, implementationVersion);
    }

    /** 读取当前发布的指纹。首次使用时可补写随包契约。 */
    public static CapabilityManifest publishedManifest(CapabilityDescriptor descriptor, CapabilitySchemaStore store,
            ObjectMapper mapper) {
        CapabilityManifest implementation = CapabilityManifest.fromDescriptor(descriptor);
        String fingerprint = store.activeFingerprint(implementation);
        if (fingerprint == null) {
            initializeSchema(descriptor, store, mapper, true);
            fingerprint = store.activeFingerprint(implementation);
        }
        if (fingerprint == null) {
            throw new IllegalArgumentException(
                    CreativeRuntimeMessages.CAPABILITY_NOT_FOUND_TEMPLATE.formatted(descriptor.name().code()));
        }
        return implementation.withSchemaSha256(fingerprint);
    }

    /** 登记随包契约，保留 Redis 中已发布的版本。 */
    static void initializeSchema(CapabilityDescriptor descriptor, CapabilitySchemaStore store, ObjectMapper mapper,
            boolean active) {
        store.initialize(CapabilityManifest.fromDescriptor(descriptor), schemaJson(mapper, descriptor.inputSchema()), active);
    }

    /** 解析资源或 Redis 中保存的 Schema。 */
    static JsonNode parseSchema(ObjectMapper mapper, String json) {
        try {
            return mapper.readTree(json);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException(CreativeRuntimeMessages.CAPABILITY_SCHEMA_INVALID, exception);
        }
    }

    /** 与原 Blueprint 使用相同的 JSON 序列化方式计算契约指纹。 */
    static String schemaJson(ObjectMapper mapper, JsonNode schema) {
        try {
            return mapper.writer().with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).writeValueAsString(schema);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                    CreativeRuntimeMessages.CAPABILITY_RESULT_SERIALIZATION_FAILED, exception);
        }
    }

    /** 读取必填的正整数型输入字段。 */
    public static long requirePositiveLong(CapabilityCommand command, String fieldName) {
        JsonNode input = Objects.isNull(command) ? null : command.input();
        JsonNode value = Objects.isNull(input) ? null : input.get(fieldName);
        if (Objects.isNull(value) || value.isNull()) {
            throw new IllegalArgumentException(
                    CreativeRuntimeMessages.CAPABILITY_INPUT_REQUIRED_TEMPLATE.formatted(fieldName));
        }
        if (!value.canConvertToLong() || value.longValue() <= 0) {
            throw new IllegalArgumentException(
                    CreativeRuntimeMessages.CAPABILITY_INPUT_INVALID_TEMPLATE.formatted(fieldName));
        }
        return value.longValue();
    }

    /** 读取可选的正整数型输入字段。 */
    public static Long optionalPositiveLong(CapabilityCommand command, String fieldName) {
        JsonNode input = Objects.isNull(command) ? null : command.input();
        JsonNode value = Objects.isNull(input) ? null : input.get(fieldName);
        if (Objects.isNull(value) || value.isNull()) {
            return null;
        }
        if (!value.canConvertToLong() || value.longValue() <= 0) {
            throw new IllegalArgumentException(
                    CreativeRuntimeMessages.CAPABILITY_INPUT_INVALID_TEMPLATE.formatted(fieldName));
        }
        return value.longValue();
    }

    /** 返回十六进制 SHA-256 摘要。 */
    public static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(CreativeRuntimeMessages.SHA_256_UNAVAILABLE, exception);
        }
    }
}
