package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.manga.agent.application.DirectorProjectTask;
import com.manga.agent.application.DirectorProjectTaskService;
import com.manga.agent.blueprint.AgentBlueprint;
import com.manga.agent.blueprint.AgentBlueprintCodec;
import com.manga.agent.blueprint.AgentBlueprintFingerprintMaterial;
import com.manga.agent.blueprint.AgentBlueprintPreflight;
import com.manga.agent.blueprint.AgentKernelKey;
import com.manga.agent.blueprint.CapabilityManifest;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetProposalService;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.agent.harness.ToolInputValidationException;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.common.exception.BusinessException;
import com.manga.config.properties.MangaRedisProperties;
import com.manga.repository.RedisKeyFactory;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;

/**
 * 验证 Capability Registry 的精确白名单和唯一注册约束。
 */
class CapabilityRegistryTests {

    /** 部署前持久化的首版工具 Schema 指纹。 */
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldReturnDescriptorsInStableMachineNameOrder() {
        CapabilityRegistry registry = new CapabilityRegistry(List.of(
                capability(CapabilityName.GET_PROJECT_OVERVIEW),
                capability(CapabilityName.GET_CHAPTER_CONTENT),
                capability(CapabilityName.GET_SCRIPT_STRUCTURE)
        ), new InMemoryCapabilitySchemaStore(), objectMapper);

        assertThat(registry.descriptors(CapabilityName.projectReadCapabilities()))
                .extracting(descriptor -> descriptor.name().code())
                .containsExactly(
                        "get_chapter_content",
                        "get_project_overview",
                        "get_script_structure"
                );
    }

    @Test
    void shouldRejectDuplicateCapabilityName() {
        MangaAgentCapability first = capability(CapabilityName.GET_PROJECT_OVERVIEW);
        MangaAgentCapability duplicate = capability(CapabilityName.GET_PROJECT_OVERVIEW);

        assertThatThrownBy(() -> new CapabilityRegistry(List.of(first, duplicate), new InMemoryCapabilitySchemaStore(), objectMapper))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(CapabilityName.GET_PROJECT_OVERVIEW.code());
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishedSchemaSurvivesRestartAndBothBlueprintVersionsResolve() throws Exception {
        Map<String, String> redisData = new HashMap<>();
        var redis = mock(StringRedisTemplate.class);
        HashOperations<String, String, String> hashes = mock(HashOperations.class);
        when(redis.<String, String>opsForHash()).thenReturn(hashes);
        when(hashes.putIfAbsent(anyString(), anyString(), anyString())).thenAnswer(invocation ->
                redisData.putIfAbsent(invocation.getArgument(1), invocation.getArgument(2)) == null);
        when(hashes.get(anyString(), anyString())).thenAnswer(invocation -> redisData.get(invocation.getArgument(1)));
        when(redis.execute(any(RedisScript.class), anyList(), anyString(), anyString(), anyString(), anyString()))
                .thenAnswer(invocation -> {
                    String activeField = invocation.getArgument(2);
                    if (!invocation.getArgument(3, String.class).equals(redisData.get(activeField))) {
                        return 0L;
                    }
                    String newFingerprint = invocation.getArgument(4);
                    redisData.put(newFingerprint, invocation.getArgument(5));
                    redisData.put(activeField, newFingerprint);
                    return 1L;
                });

        var keys = new RedisKeyFactory(new MangaRedisProperties("manga-test", null));
        var store = new RedisCapabilitySchemaStore(redis, keys);
        CapabilityName name = CapabilityName.GET_PROJECT_OVERVIEW;
        var original = new CapabilityRegistry(List.of(capability(name)), store, objectMapper);
        var before = original.publishedManifest(name);
        var edited = objectMapper.readTree("""
                {"type":"object","properties":{},"additionalProperties":false,"title":"项目概览"}
                """);
        var management = new CapabilitySchemaManagementService(original);
        var updated = management.publish(name.code(), edited, etag(before));
        assertThatThrownBy(() -> management.publish(name.code(), edited, etag(before)))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.PRECONDITION_FAILED));

        var restarted = new CapabilityRegistry(List.of(capability(name)), store, objectMapper);
        var codec = new AgentBlueprintCodec(objectMapper);
        var preflight = new AgentBlueprintPreflight(codec, restarted);
        var oldBlueprint = blueprint(codec, List.of(before));
        var newBlueprint = blueprint(codec, List.of(restarted.publishedManifest(name)));
        assertThat(newBlueprint.capabilities()).containsExactly(updated.manifest());
        assertThat(newBlueprint.kernelKey()).isNotEqualTo(oldBlueprint.kernelKey());
        preflight.validate(oldBlueprint);
        preflight.validate(newBlueprint);
        assertThat(restarted.require(before).descriptor().inputSchema().has("title")).isFalse();
        assertThat(restarted.require(updated.manifest()).descriptor().inputSchema()).isEqualTo(edited);

        redisData.put(before.schemaSha256(), objectMapper.writeValueAsString(edited));
        assertThatThrownBy(() -> preflight.validate(oldBlueprint)).isInstanceOf(AgentRuntimeException.class);
    }

    @Test
    void invalidSchemaLeavesPublishedVersionUnchanged() throws Exception {
        CapabilityName name = CapabilityName.GET_PROJECT_OVERVIEW;
        var registry = new CapabilityRegistry(List.of(capability(name)), new InMemoryCapabilitySchemaStore(), objectMapper);
        var original = registry.publishedManifest(name);
        var invalid = objectMapper.readTree("""
                {"type":"object","properties":{"projectId":{"type":"long"}}}
                """);

        assertThatThrownBy(() -> new CapabilitySchemaManagementService(registry).publish(name.code(), invalid, etag(original)))
                .isInstanceOf(BusinessException.class);
        assertThat(registry.publishedManifest(name)).isEqualTo(original);
    }

    @Test
    void rejectsIncompatibleFieldsAndRequiresPublishedEtag() throws Exception {
        CapabilityName name = CapabilityName.GET_PROJECT_OVERVIEW;
        var registry = new CapabilityRegistry(List.of(capability(name)), new InMemoryCapabilitySchemaStore(), objectMapper);
        var management = new CapabilitySchemaManagementService(registry);
        var original = management.current(name.code());
        var incompatible = objectMapper.readTree("""
                {"type":"object","properties":{"unknownField":{"type":"string"}},"additionalProperties":false}
                """);

        assertThatThrownBy(() -> management.publish(name.code(), incompatible, etag(original.manifest())))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> management.publish(name.code(), original.inputSchema(), null))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.PRECONDITION_REQUIRED));
        assertThat(registry.publishedManifest(name)).isEqualTo(original.manifest());
    }

    @Test
    void initializesBundledVersionAfterRedisRecoversWithoutSubstitutingHotVersions() {
        CapabilityName name = CapabilityName.GET_PROJECT_OVERVIEW;
        var candidate = capability(name);
        var manifest = CapabilityManifest.fromDescriptor(candidate.descriptor());
        var store = spy(new InMemoryCapabilitySchemaStore());
        doThrow(new RedisConnectionFailureException("Redis offline")).doCallRealMethod()
                .when(store).initialize(any(), anyString(), anyBoolean());
        var registry = new CapabilityRegistry(List.of(candidate), store, objectMapper);

        assertThat(registry.publishedManifest(name)).isEqualTo(manifest);
        assertThat(registry.require(manifest).descriptor().inputSchema()).isEqualTo(candidate.descriptor().inputSchema());
        assertThatThrownBy(() -> registry.require(manifest.withSchemaSha256("0".repeat(64))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tightenedConstraintsApplyOnlyToRunsWithPublishedSchema() {
        CapabilityName name = CapabilityName.GET_CHAPTER_CONTENT;
        var descriptor = CapabilityContractSupport.readOnlyResourceDescriptor(objectMapper, name, "章节", 1);
        var result = new CapabilityResult(objectMapper.createObjectNode().put("read", true));
        var capability = new VersionedAgentCapability(descriptor, (command, context) -> result);
        var registry = new CapabilityRegistry(List.of(capability), new InMemoryCapabilitySchemaStore(), objectMapper);
        var management = new CapabilitySchemaManagementService(registry);
        var baseline = registry.publishedManifest(name);
        var chapterOne = new CapabilityCommand(objectMapper.createObjectNode().put("chapterId", 1), "read-chapter");

        var loosened = descriptor.inputSchema().deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode) loosened.path("properties").path("chapterId")).put("minimum", 0);
        assertThatThrownBy(() -> management.publish(name.code(), loosened, etag(baseline)))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));

        var tightened = descriptor.inputSchema().deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode) tightened.path("properties").path("chapterId")).put("minimum", 2);
        var updated = management.publish(name.code(), tightened, etag(baseline));
        assertThat(registry.require(baseline).execute(chapterOne, null)).isEqualTo(result);
        assertThatThrownBy(() -> registry.require(updated.manifest()).execute(chapterOne, null))
                .isInstanceOf(ToolInputValidationException.class);
        var chapterTwo = new CapabilityCommand(objectMapper.createObjectNode().put("chapterId", 2), "read-chapter");
        assertThat(registry.require(updated.manifest()).execute(chapterTwo, null)).isEqualTo(result);
    }

    @Test
    void bundledFieldDescriptionsAreVisibleWithoutChangingTheFrozenContract() throws Exception {
        CapabilityName name = CapabilityName.PROPOSE_PROJECT_EDIT;
        var tool = new ProposeProjectEditCapability(mock(ChangeSetProposalService.class), objectMapper);
        var store = new InMemoryCapabilitySchemaStore();
        var registry = new CapabilityRegistry(List.of(tool), store, objectMapper);
        var management = new CapabilitySchemaManagementService(registry);
        var original = management.current(name.code());
        String field = "/properties/metadata/properties/description";
        String note = original.inputSchema().at(field).path("description").asText();

        assertThat(note).contains("项目简介");
        var stored = objectMapper.readTree(store.read(original.manifest()));
        assertThat(stored.at(field).path("type").asText()).isEqualTo("string");
        assertThat(stored.at(field).has("description")).isFalse();

        var proposed = original.inputSchema().deepCopy();
        ((ObjectNode) proposed.at(field)).put("description", "临时提交的文字");
        var updated = management.publish(name.code(), proposed, etag(original.manifest()));
        assertThat(updated.manifest()).isEqualTo(original.manifest());
        assertThat(updated.inputSchema().at(field).path("description").asText()).isEqualTo(note);
        assertThat(registry.require(original.manifest()).descriptor().inputSchema().at(field).path("description").asText())
                .isEqualTo(note);
    }

    @Test
    void projectToolsExposeOnlySupportedOperations() {
        var proposals = mock(ChangeSetProposalService.class);
        var service = mock(DirectorProjectTaskService.class);
        var codec = mock(ChangeSetCodec.class);
        var registry = new CapabilityRegistry(List.of(
                new ProposeAssetEditCapability(proposals, objectMapper),
                new ProposeProjectEditCapability(proposals, objectMapper),
                new StartProjectTaskCapability(service, proposals, codec, objectMapper),
                new StartPromptDraftCapability(service, codec, objectMapper)
        ), new InMemoryCapabilitySchemaStore(), objectMapper);
        var tasks = registry.require(CapabilityName.START_PROJECT_TASK).descriptor().inputSchema();
        assertThat(tasks.at("/properties/operationType/enum"))
                .isEqualTo(objectMapper.valueToTree(DirectorProjectTask.Operation.values()));
        var drafts = registry.require(CapabilityName.START_PROMPT_DRAFT).descriptor().inputSchema();
        assertThat(drafts.at("/properties/field/enum"))
                .isEqualTo(objectMapper.valueToTree(List.of("IMAGE_PROMPT", "IMAGE_NEGATIVE_PROMPT")));
        var edits = registry.require(CapabilityName.PROPOSE_PROJECT_EDIT).descriptor().inputSchema();
        assertThat(edits.at("/properties/action/enum"))
                .isEqualTo(objectMapper.valueToTree(com.manga.agent.changeset.ProjectEdit.Action.values()));
        var assets = registry.require(CapabilityName.PROPOSE_ASSET_EDIT).descriptor().inputSchema();
        assertThat(assets.at("/properties/action/enum"))
                .isEqualTo(objectMapper.valueToTree(com.manga.agent.changeset.AssetEdit.Action.values()));
        assertThat(assets.at("/properties/visual/properties/prompt/maxLength").asInt()).isEqualTo(12000);
    }
    private String etag(CapabilityManifest manifest) {
        return "\"" + manifest.schemaSha256() + "\"";
    }

    /** 按运行时当前方式注册已升级的工具。 */
    private AgentBlueprint blueprint(AgentBlueprintCodec codec, List<CapabilityManifest> manifests) {
        var material = new AgentBlueprintFingerprintMaterial(AgentProfileKey.MANGA_DIRECTOR, 1L, null,
                "项目管理助手", Map.of(), manifests, AgentPermissionPolicy.PROPOSE_CHANGES, 10);
        String fingerprint = codec.fingerprint(material);
        return new AgentBlueprint(new AgentKernelKey(fingerprint), material.profileKey(), material.profileVersion(),
                material.model(), material.systemPrompt(), material.stableVariables(), manifests, material.permissionPolicy(),
                material.maxTurns(), fingerprint);
    }

    private MangaAgentCapability capability(CapabilityName name) {
        CapabilityDescriptor descriptor = CapabilityContractSupport.readOnlyDescriptor(
                objectMapper,
                name,
                name.code(),
                "{\"type\":\"object\",\"properties\":{},\"additionalProperties\":false}",
                1
        );
        return new MangaAgentCapability() {
            @Override
            public CapabilityDescriptor descriptor() {
                return descriptor;
            }

            @Override
            public CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context) {
                return new CapabilityResult(objectMapper.createObjectNode()
                        .put("permission", AgentPermissionPolicy.READ_ONLY.name()));
            }
        };
    }
}
