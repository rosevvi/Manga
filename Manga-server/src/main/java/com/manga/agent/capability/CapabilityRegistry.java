package com.manga.agent.capability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.manga.agent.blueprint.CapabilityManifest;
import com.manga.agent.domain.CreativeRuntimeMessages;
import com.manga.agent.harness.ToolInputValidationException;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 按稳定名称维护精确的 Manga Agent Capability 白名单。
 */
@Component
@Slf4j
public class CapabilityRegistry {

    /** 新 Blueprint 可使用的当前实现。 */
    private final Map<CapabilityName, MangaAgentCapability> capabilities;
    /** 每个工具注册的 Java 实现版本。 */
    private final Map<CapabilityName, Map<Long, MangaAgentCapability>> versions;
    private final CapabilitySchemaStore schemas;
    private final ObjectMapper mapper;

    /** 建立能力索引，并把随包版本登记到 Redis。 */
    public CapabilityRegistry(List<MangaAgentCapability> candidates, CapabilitySchemaStore schemas, ObjectMapper mapper) {
        this.schemas = schemas;
        this.mapper = mapper;
        EnumMap<CapabilityName, MangaAgentCapability> indexed = new EnumMap<>(CapabilityName.class);
        Map<CapabilityName, Map<Long, MangaAgentCapability>> byName = new EnumMap<>(CapabilityName.class);
        for (MangaAgentCapability candidate : candidates) {
            CapabilityDescriptor current = candidate.descriptor();
            CapabilityName name = current.name();
            MangaAgentCapability registered = new VersionedAgentCapability(current, candidate::execute);
            if (Objects.nonNull(indexed.put(name, registered))) {
                throw duplicate(name);
            }
            Map<Long, MangaAgentCapability> byVersion = new HashMap<>();
            byVersion.put(current.implementationVersion(), registered);
            for (MangaAgentCapability legacy : candidate.legacyVersions()) {
                CapabilityDescriptor descriptor = legacy.descriptor();
                if (descriptor.name() != name || byVersion.putIfAbsent(descriptor.implementationVersion(), legacy) != null) {
                    throw duplicate(name);
                }
            }
            byName.put(name, Map.copyOf(byVersion));
        }
        capabilities = Map.copyOf(indexed);
        versions = Map.copyOf(byName);
        try {
            versions.forEach((name, implementations) -> implementations.values()
                    .forEach(implementation -> initialize(implementation, implementation == capabilities.get(name))));
        } catch (DataAccessException failure) {
            log.warn("Tool schema initialization deferred: {}", failure.getClass().getSimpleName());
        }
    }

    /** 按冻结指纹读取 Schema，并绑定原 Java 实现。 */
    public MangaAgentCapability require(CapabilityManifest manifest) {
        MangaAgentCapability capability = versions.getOrDefault(manifest.name(), Map.of())
                .get(manifest.implementationVersion());
        if (Objects.isNull(capability)) {
            throw missing(manifest.name());
        }
        CapabilityDescriptor implementation = capability.descriptor();
        if (!CapabilityManifest.fromDescriptor(implementation).withSchemaSha256(manifest.schemaSha256()).equals(manifest)) {
            throw missing(manifest.name());
        }
        String json = schemas.read(manifest);
        if (json == null && implementation.schemaSha256().equals(manifest.schemaSha256())) {
            initialize(capability, capability == capabilities.get(manifest.name()));
            json = schemas.read(manifest);
        }
        if (Objects.isNull(json) || !manifest.schemaSha256().equals(CapabilityContractSupport.sha256(json))) {
            throw missing(manifest.name());
        }
        JsonNode schema = CapabilityContractSupport.parseSchema(mapper, json);
        JsonNode described = CapabilitySchemaDescriptions.describe(schema, implementation.fieldDescriptions());
        CapabilityDescriptor resolved = new CapabilityDescriptor(manifest.name(), implementation.description(), () -> described,
                manifest.schemaSha256(), manifest.readOnly(), manifest.concurrencySafe(), manifest.requiredPermission(),
                manifest.implementationVersion(), implementation.fieldDescriptions());
        if (implementation.schemaSha256().equals(manifest.schemaSha256())) {
            return new VersionedAgentCapability(resolved, capability::execute);
        }

        var validator = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_7,
                builder -> builder.schemaLoader(loader -> loader.fetchRemoteResources(false))).getSchema(schema);
        return new VersionedAgentCapability(resolved, (command, context) -> {
            var errors = validator.validate(Objects.requireNonNullElse(command.input(), NullNode.getInstance()));
            if (!errors.isEmpty()) {
                throw new ToolInputValidationException(errors.stream()
                        .map(error -> new ToolInputValidationException.FieldIssue(error.getInstanceLocation().toString(),
                                CreativeRuntimeMessages.CAPABILITY_SCHEMA_INPUT_MISMATCH))
                        .distinct().toList());
            }
            return capability.execute(command, context);
        });
    }

    /** 返回当前发布的工具定义。 */
    public MangaAgentCapability require(CapabilityName name) {
        return require(publishedManifest(name));
    }

    /** 冻结当前发布指纹，无需为编译 Blueprint 载入完整 Schema。 */
    public CapabilityManifest publishedManifest(CapabilityName name) {
        MangaAgentCapability capability = currentImplementation(name);
        CapabilityManifest implementation = CapabilityManifest.fromDescriptor(capability.descriptor());
        String fingerprint = schemas.activeFingerprint(implementation);
        if (fingerprint == null) {
            initialize(capability, true);
            fingerprint = schemas.activeFingerprint(implementation);
        }
        if (Objects.isNull(fingerprint)) {
            throw missing(name);
        }
        return implementation.withSchemaSha256(fingerprint);
    }

    /** 发布已校验的模型参数配置，保留同一个 Java 实现。 */
    CapabilityManifest publishSchema(CapabilityName name, JsonNode schema, String expectedFingerprint) {
        CapabilityManifest implementation = publishedManifest(name);
        String json = CapabilityContractSupport.schemaJson(mapper, schema);
        CapabilityManifest published = implementation.withSchemaSha256(CapabilityContractSupport.sha256(json));
        return schemas.publish(published, json, expectedFingerprint) ? published : null;
    }

    /** 读取随 Java 实现发布的参数约束，用于审查热更新。 */
    JsonNode bundledSchema(CapabilityName name) {
        return currentImplementation(name).descriptor().inputSchema();
    }

    /** 补齐当前 Java 实现的字段说明，发布响应无需再次读取 Redis。 */
    JsonNode describeSchema(CapabilityName name, JsonNode contract) {
        return CapabilitySchemaDescriptions.describe(contract, currentImplementation(name).descriptor().fieldDescriptions());
    }

    private MangaAgentCapability currentImplementation(CapabilityName name) {
        MangaAgentCapability capability = capabilities.get(name);
        if (Objects.isNull(capability)) {
            throw missing(name);
        }
        return capability;
    }

    private void initialize(MangaAgentCapability capability, boolean active) {
        CapabilityDescriptor descriptor = capability.descriptor();
        String json = CapabilityContractSupport.schemaJson(mapper, descriptor.inputSchema());
        schemas.initialize(CapabilityManifest.fromDescriptor(descriptor), json, active);
    }

    /** 返回指定白名单对应的稳定排序能力清单。 */
    public List<CapabilityDescriptor> descriptors(Set<CapabilityName> whitelist) {
        return whitelist.stream()
                .sorted(Comparator.comparing(CapabilityName::code))
                .map(this::require)
                .map(MangaAgentCapability::descriptor)
                .toList();
    }

    /** 返回白名单当前发布的工具快照，顺序与原 Blueprint 一致。 */
    public List<CapabilityManifest> manifests(Set<CapabilityName> whitelist) {
        return whitelist.stream()
                .sorted(Comparator.comparing(CapabilityName::code))
                .map(this::publishedManifest)
                .toList();
    }

    private IllegalArgumentException missing(CapabilityName name) {
        return new IllegalArgumentException(CreativeRuntimeMessages.CAPABILITY_NOT_FOUND_TEMPLATE.formatted(name.code()));
    }

    /** 拒绝同名当前实现或重复归属的历史契约。 */
    private static IllegalStateException duplicate(CapabilityName name) {
        return new IllegalStateException(CreativeRuntimeMessages.CAPABILITY_DUPLICATED_TEMPLATE.formatted(name.code()));
    }
}
