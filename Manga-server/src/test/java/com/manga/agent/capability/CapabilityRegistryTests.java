package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import com.manga.agent.event.ToolActivitySummaries;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.agent.harness.CapabilityToolkitFactory;
import com.manga.agent.harness.ToolExecutionSupport;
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
    private static final String LEGACY_ASSET_SCHEMA_SHA = "50f649631e383421535d2dfe6d481bf9eaaec698c967d4e8de50d08ee671ad62";
    private static final String LEGACY_PROJECT_SCHEMA_SHA = "e661b52ac08df2e0c9928d731c2cc265cb5ac771cfaecd715f7653784979a788";
    private static final String LEGACY_DRAFT_SCHEMA_SHA = "9757de2fbaa612a24341493e72142b7acd94824496ae62d57f878766252f60fc";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldReturnDescriptorsInStableMachineNameOrder() {
        CapabilityRegistry registry = new CapabilityRegistry(List.of(
                capability(CapabilityName.LIST_STORYBOARD_SHOTS),
                capability(CapabilityName.GET_PROJECT_OVERVIEW),
                capability(CapabilityName.GET_CHAPTER_CONTENT),
                capability(CapabilityName.GET_SCRIPT_STRUCTURE)
        ), new InMemoryCapabilitySchemaStore(), objectMapper);

        assertThat(registry.descriptors(CapabilityName.phaseTwoReadOnlyCapabilities()))
                .extracting(descriptor -> descriptor.name().code())
                .containsExactly(
                        "get_chapter_content",
                        "get_project_overview",
                        "get_script_structure",
                        "list_storyboard_shots"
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
    void restoresTheFrozenSchemasAndUsesCurrentVersionsForNewRuns() {
        var registry = upgradedRegistry();
        var codec = new AgentBlueprintCodec(objectMapper);
        var preflight = new AgentBlueprintPreflight(codec, registry);
        List<CapabilityManifest> legacy = List.of(
                legacyManifest(CapabilityName.PROPOSE_ASSET_EDIT, LEGACY_ASSET_SCHEMA_SHA),
                legacyManifest(CapabilityName.PROPOSE_PROJECT_EDIT, LEGACY_PROJECT_SCHEMA_SHA),
                legacyManifest(CapabilityName.START_PROMPT_DRAFT, LEGACY_DRAFT_SCHEMA_SHA));
        AgentBlueprint restored = codec.deserialize(codec.serialize(blueprint(codec, legacy)));

        preflight.validate(restored);
        var toolkit = new CapabilityToolkitFactory(registry, objectMapper,
                mock(ToolActivitySummaries.class), mock(ToolExecutionSupport.class)).create(restored);
        assertThat(toolkit.getToolNames()).containsExactlyInAnyOrder(
                CapabilityName.PROPOSE_ASSET_EDIT.code(), CapabilityName.PROPOSE_PROJECT_EDIT.code(),
                CapabilityName.START_PROMPT_DRAFT.code());
        for (CapabilityManifest manifest : legacy) {
            assertThat(CapabilityManifest.fromDescriptor(registry.require(manifest).descriptor())).isEqualTo(manifest);
            long currentVersion = switch (manifest.name()) {
                case PROPOSE_ASSET_EDIT -> 5L;
                case START_PROMPT_DRAFT -> 3L;
                default -> 2L;
            };
            assertThat(registry.require(manifest.name()).descriptor().implementationVersion()).isEqualTo(currentVersion);
        }

        var unknown = legacyManifest(CapabilityName.PROPOSE_ASSET_EDIT, "0".repeat(64));
        assertThatThrownBy(() -> preflight.validate(blueprint(codec, List.of(unknown))))
                .isInstanceOf(AgentRuntimeException.class);
    }

    @Test
    void restoredProposalToolsRejectFieldsAndLengthsOnlyAllowedInNewVersions() throws Exception {
        var registry = upgradedRegistry();
        var asset = registry.require(legacyManifest(CapabilityName.PROPOSE_ASSET_EDIT, LEGACY_ASSET_SCHEMA_SHA));
        var project = registry.require(legacyManifest(CapabilityName.PROPOSE_PROJECT_EDIT, LEGACY_PROJECT_SCHEMA_SHA));
        var newAssetField = objectMapper.readTree("{\"visual\":{\"promptZh\":\"译文\"}}");
        var overlongOldPrompt = objectMapper.createObjectNode();
        overlongOldPrompt.putObject("visual").put("prompt", "x".repeat(501));
        var newShotField = objectMapper.readTree("{\"shot\":{\"videoPromptZh\":\"译文\"}}");

        assertThatThrownBy(() -> asset.execute(new CapabilityCommand(newAssetField, "asset"), null))
                .isInstanceOf(ToolInputValidationException.class);
        assertThatThrownBy(() -> asset.execute(new CapabilityCommand(overlongOldPrompt, "length"), null))
                .isInstanceOf(ToolInputValidationException.class);
        assertThatThrownBy(() -> project.execute(new CapabilityCommand(newShotField, "shot"), null))
                .isInstanceOf(ToolInputValidationException.class);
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

        assertThat(original.manifest().schemaSha256())
                .isEqualTo("9e1dfe5f4206dfcad04c2bfdcbba3022cd0bebaa9b31b172584d6dfb139f783f");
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
    void proposeVideoGenerationV3MatchesBusinessLimitsWhileLegacyV1AndV2PreserveOldCaps() throws Exception {
        var proposals = mock(ChangeSetProposalService.class);
        var videoCapability = new ProposeVideoGenerationCapability(proposals, objectMapper);
        var registry = new CapabilityRegistry(List.of(videoCapability), new InMemoryCapabilitySchemaStore(), objectMapper);

        var current = registry.require(CapabilityName.PROPOSE_VIDEO_GENERATION);
        assertThat(current.descriptor().implementationVersion()).isEqualTo(3L);
        assertThat(current.descriptor().inputSchema().at("/properties/prompt/maxLength").asInt()).isEqualTo(15000);
        assertThat(current.descriptor().inputSchema().at("/properties/seconds/maximum").asInt()).isEqualTo(15);

        CapabilityManifest v1Manifest = CapabilityManifest.fromDescriptor(videoCapability.legacyVersions().get(0).descriptor());
        CapabilityManifest v2Manifest = CapabilityManifest.fromDescriptor(videoCapability.legacyVersions().get(1).descriptor());
        assertThat(v1Manifest.implementationVersion()).isEqualTo(1L);
        assertThat(v2Manifest.implementationVersion()).isEqualTo(2L);

        var codec = new AgentBlueprintCodec(objectMapper);
        var preflight = new AgentBlueprintPreflight(codec, registry);
        preflight.validate(blueprint(codec, List.of(v1Manifest)));
        preflight.validate(blueprint(codec, List.of(v2Manifest)));
        preflight.validate(blueprint(codec, List.of(registry.publishedManifest(CapabilityName.PROPOSE_VIDEO_GENERATION))));

        var v1 = registry.require(v1Manifest);
        var v2 = registry.require(v2Manifest);
        var overV1Prompt = objectMapper.createObjectNode()
                .put("shotId", 1).put("prompt", "a".repeat(4001)).put("seconds", 5).put("aspectRatio", "16:9");
        var overV2Prompt = objectMapper.createObjectNode()
                .put("shotId", 1).put("prompt", "a".repeat(6001)).put("seconds", 5).put("aspectRatio", "16:9");
        var overLegacySeconds = objectMapper.createObjectNode()
                .put("shotId", 1).put("prompt", "a".repeat(100)).put("seconds", 15).put("aspectRatio", "16:9");

        assertThatThrownBy(() -> v1.execute(new CapabilityCommand(overV1Prompt, "v1-prompt"), null))
                .isInstanceOf(ToolInputValidationException.class);
        assertThatThrownBy(() -> v1.execute(new CapabilityCommand(overLegacySeconds, "v1-seconds"), null))
                .isInstanceOf(ToolInputValidationException.class);
        assertThatThrownBy(() -> v2.execute(new CapabilityCommand(overV2Prompt, "v2-prompt"), null))
                .isInstanceOf(ToolInputValidationException.class);
        assertThatThrownBy(() -> v2.execute(new CapabilityCommand(overLegacySeconds, "v2-seconds"), null))
                .isInstanceOf(ToolInputValidationException.class);

        var validV3Input = objectMapper.createObjectNode()
                .put("shotId", 1).put("prompt", "a".repeat(15000)).put("seconds", 15).put("aspectRatio", "16:9");
        assertThat(current.execute(new CapabilityCommand(validV3Input, "v3-ok"), null)).isNotNull();
    }

    @Test
    void unifiedImageAssetAndStoryboardCapabilitiesMatchBusinessLimitsWhilePreservingLegacyVersions() throws Exception {
        var proposals = mock(ChangeSetProposalService.class);
        var imageCapability = new ProposeImageGenerationCapability(proposals, objectMapper);
        var assetCapability = new ProposeAssetEditCapability(proposals, objectMapper);
        var storyboardCapability = new ProposeStoryboardChangeCapability(proposals, objectMapper);
        var registry = new CapabilityRegistry(
                List.of(imageCapability, assetCapability, storyboardCapability),
                new InMemoryCapabilitySchemaStore(),
                objectMapper);
        var codec = new AgentBlueprintCodec(objectMapper);
        var preflight = new AgentBlueprintPreflight(codec, registry);

        // 1. 图片生成提案：v4 支持 12000 字与 APIMART，历史 v3 保持 6000 字与非 APIMART
        var imageCurrent = registry.require(CapabilityName.PROPOSE_IMAGE_GENERATION);
        assertThat(imageCurrent.descriptor().implementationVersion()).isEqualTo(4L);
        assertThat(imageCurrent.descriptor().inputSchema().at("/properties/prompt/maxLength").asInt()).isEqualTo(12000);
        var validImageV4 = objectMapper.createObjectNode()
                .put("shotId", 1).put("provider", "APIMART").put("model", "seedream-4-0")
                .put("prompt", "p".repeat(12000)).put("width", 1024).put("height", 1024);
        assertThat(imageCurrent.execute(new CapabilityCommand(validImageV4, "img-v4"), null)).isNotNull();

        CapabilityManifest imageV3Manifest = CapabilityManifest.fromDescriptor(
                imageCapability.legacyVersions().get(2).descriptor());
        preflight.validate(blueprint(codec, List.of(imageV3Manifest)));
        var imageV3 = registry.require(imageV3Manifest);
        var overV3ImagePrompt = objectMapper.createObjectNode()
                .put("shotId", 1).put("provider", "MINIMAX").put("model", "m")
                .put("prompt", "p".repeat(6001)).put("width", 1024).put("height", 1024);
        var apiMartInV3 = objectMapper.createObjectNode()
                .put("shotId", 1).put("provider", "APIMART").put("model", "m")
                .put("prompt", "ok").put("width", 1024).put("height", 1024);
        assertThatThrownBy(() -> imageV3.execute(new CapabilityCommand(overV3ImagePrompt, "img-v3-len"), null))
                .isInstanceOf(ToolInputValidationException.class);
        assertThatThrownBy(() -> imageV3.execute(new CapabilityCommand(apiMartInV3, "img-v3-provider"), null))
                .isInstanceOf(ToolInputValidationException.class);

        // 2. 资产编辑提案：v5 支持 12000 字双语提示词与 APIMART，历史 v4 保持 6000 字
        var assetCurrent = registry.require(CapabilityName.PROPOSE_ASSET_EDIT);
        assertThat(assetCurrent.descriptor().implementationVersion()).isEqualTo(5L);
        assertThat(assetCurrent.descriptor().inputSchema().at("/properties/visual/properties/prompt/maxLength").asInt())
                .isEqualTo(12000);
        assertThat(assetCurrent.descriptor().inputSchema().at("/properties/visual/properties/promptZh/maxLength").asInt())
                .isEqualTo(12000);
        var validAssetV5 = objectMapper.createObjectNode().put("action", "SAVE_VISUAL").put("assetId", 1);
        validAssetV5.putObject("visual")
                .put("visualKind", "FRONT")
                .put("provider", "APIMART")
                .put("prompt", "a".repeat(12000))
                .put("promptZh", "中".repeat(12000));
        assertThat(assetCurrent.execute(new CapabilityCommand(validAssetV5, "asset-v5"), null)).isNotNull();

        CapabilityManifest assetV4Manifest = CapabilityManifest.fromDescriptor(
                assetCapability.legacyVersions().get(3).descriptor());
        preflight.validate(blueprint(codec, List.of(assetV4Manifest)));
        var assetV4 = registry.require(assetV4Manifest);
        var overV4AssetPrompt = objectMapper.createObjectNode().put("action", "SAVE_VISUAL").put("assetId", 1);
        overV4AssetPrompt.putObject("visual").put("visualKind", "FRONT").put("prompt", "a".repeat(6001));
        assertThatThrownBy(() -> assetV4.execute(new CapabilityCommand(overV4AssetPrompt, "asset-v4-len"), null))
                .isInstanceOf(ToolInputValidationException.class);

        // 3. 分镜草稿追加提案：v2 支持 6000 字导演演出备注，历史 v1 保持 2000 字
        var storyboardCurrent = registry.require(CapabilityName.PROPOSE_STORYBOARD_CHANGE);
        assertThat(storyboardCurrent.descriptor().implementationVersion()).isEqualTo(2L);
        assertThat(storyboardCurrent.descriptor().inputSchema()
                .at("/properties/shots/items/properties/notes/maxLength").asInt()).isEqualTo(6000);
        var validStoryboardV2 = objectMapper.createObjectNode().put("chapterId", 1);
        validStoryboardV2.putArray("shots").addObject().put("title", "镜头1").put("notes", "演".repeat(6000));
        assertThat(storyboardCurrent.execute(new CapabilityCommand(validStoryboardV2, "sb-v2"), null)).isNotNull();

        CapabilityManifest storyboardV1Manifest = CapabilityManifest.fromDescriptor(
                storyboardCapability.legacyVersions().get(0).descriptor());
        preflight.validate(blueprint(codec, List.of(storyboardV1Manifest)));
        var storyboardV1 = registry.require(storyboardV1Manifest);
        var overV1StoryboardNotes = objectMapper.createObjectNode().put("chapterId", 1);
        overV1StoryboardNotes.putArray("shots").addObject().put("title", "镜头1").put("notes", "演".repeat(2001));
        assertThatThrownBy(() -> storyboardV1.execute(new CapabilityCommand(overV1StoryboardNotes, "sb-v1-notes"), null))
                .isInstanceOf(ToolInputValidationException.class);

        // 4. 启动项目专用任务：v2 支持 15 秒 / 15000 字视频参数，历史 v1 保持 12 秒上限
        var taskService = mock(DirectorProjectTaskService.class);
        var startedRun = new com.manga.agent.application.CreativeRunStartResult(
                "run-video-15s", null, 1L, com.manga.agent.domain.CreativeRunStatus.QUEUED, null, null, null, null);
        when(taskService.start(any(), any())).thenReturn(startedRun);
        var startTaskCapability = new StartProjectTaskCapability(
                taskService, proposals, new ChangeSetCodec(objectMapper, jakarta.validation.Validation.buildDefaultValidatorFactory().getValidator()), objectMapper);
        var taskRegistry = new CapabilityRegistry(List.of(startTaskCapability), new InMemoryCapabilitySchemaStore(), objectMapper);
        var taskCurrent = taskRegistry.require(CapabilityName.START_PROJECT_TASK);
        assertThat(taskCurrent.descriptor().implementationVersion()).isEqualTo(2L);
        assertThat(taskCurrent.descriptor().inputSchema().at("/properties/video/properties/seconds/maximum").asInt())
                .isEqualTo(15);
        assertThat(taskCurrent.descriptor().inputSchema().at("/properties/video/properties/prompt/maxLength").asInt())
                .isEqualTo(15000);
        var validVideoTaskV2 = objectMapper.createObjectNode()
                .put("operationType", "GENERATE_SHOT_VIDEO")
                .put("resourceId", 9);
        validVideoTaskV2.putObject("video")
                .put("prompt", "v".repeat(15000))
                .put("seconds", 15)
                .put("aspectRatio", "16:9");
        assertThat(taskCurrent.execute(new CapabilityCommand(validVideoTaskV2, "task-v2"), null)).isNotNull();

        CapabilityManifest taskV1Manifest = CapabilityManifest.fromDescriptor(
                startTaskCapability.legacyVersions().get(0).descriptor());
        var taskV1 = taskRegistry.require(taskV1Manifest);
        assertThatThrownBy(() -> taskV1.execute(new CapabilityCommand(validVideoTaskV2, "task-v1-15s"), null))
                .isInstanceOf(ToolInputValidationException.class);
    }

    private String etag(CapabilityManifest manifest) {
        return "\"" + manifest.schemaSha256() + "\"";
    }

    /** 按运行时当前方式注册已升级的工具。 */
    private CapabilityRegistry upgradedRegistry() {
        var proposals = mock(ChangeSetProposalService.class);
        return new CapabilityRegistry(List.of(
                new ProposeAssetEditCapability(proposals, objectMapper),
                new ProposeProjectEditCapability(proposals, objectMapper),
                new StartPromptDraftCapability(mock(DirectorProjectTaskService.class), mock(ChangeSetCodec.class), objectMapper)
        ), new InMemoryCapabilitySchemaStore(), objectMapper);
    }

    /** 构造携带历史工具契约的指纹材料。 */
    private CapabilityManifest legacyManifest(CapabilityName name, String digest) {
        return new CapabilityManifest(name, digest, false, false, AgentPermissionPolicy.PROPOSE_CHANGES, 1);
    }

    /** 生成可验证的冻结规格，模拟工作进程重启后的恢复。 */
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
