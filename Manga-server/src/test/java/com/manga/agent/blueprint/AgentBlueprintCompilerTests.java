package com.manga.agent.blueprint;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.capability.CapabilityContractSupport;
import com.manga.agent.capability.CapabilityDescriptor;
import com.manga.agent.capability.CapabilityName;
import com.manga.agent.capability.CapabilityRegistry;
import com.manga.agent.capability.InMemoryCapabilitySchemaStore;
import com.manga.agent.capability.MangaAgentCapability;
import com.manga.agent.config.CreativeAgentProperties;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.profile.AgentModelPolicy;
import com.manga.agent.profile.AgentModelSelection;
import com.manga.agent.profile.AgentProfile;
import com.manga.agent.profile.AgentProfileDefinition;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.agent.profile.AgentProfileSource;
import com.manga.agent.model.ModelConfigurationFingerprint;
import com.manga.agent.model.AgentModelProviderRegistry;
import com.manga.agent.model.OpenAiCompatibleChatModelProvider;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.AiProxyType;
import com.manga.common.enums.ModelWebSearchMode;
import com.manga.entity.AiProviderConfig;
import com.manga.repository.AiProviderConfigRepository;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 验证 Blueprint 指纹稳定性、敏感信息隔离和只读权限约束。
 */
class AgentBlueprintCompilerTests {

    /** 用于验证模型配置归属和请求数据不进入 Blueprint 的测试用户。 */
    private static final long USER_ID = 18L;
    /** 用于断言敏感密文不会进入 Blueprint 快照的测试标记。 */
    private static final String API_KEY_CIPHERTEXT = "encrypted-api-key-material";
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldProduceStableSnapshotWithoutSensitiveOrRequestScopedValues() throws Exception {
        AgentBlueprintCompiler compiler = compiler(modelConfig("model-a", API_KEY_CIPHERTEXT));
        AgentBlueprintCompileRequest request = new AgentBlueprintCompileRequest(
                USER_ID,
                AgentProfileKey.MANGA_DIRECTOR,
                AgentPermissionPolicy.READ_ONLY,
                null,
                Map.of("language", "zh-CN")
        );

        CompiledAgentBlueprint first = compiler.compile(request);
        CompiledAgentBlueprint second = compiler.compile(request);

        assertThat(first.blueprint().fingerprint()).isEqualTo(second.blueprint().fingerprint());
        assertThat(first.blueprint().kernelKey()).isEqualTo(second.blueprint().kernelKey());
        assertThat(first.snapshotJson())
                .doesNotContain(API_KEY_CIPHERTEXT)
                .contains("manga_director", "get_project_overview", "model-a");
        assertThat(objectMapper.readTree(first.snapshotJson()).has("userId")).isFalse();
        assertThat(objectMapper.readTree(first.snapshotJson()).has("projectId")).isFalse();
        assertThat(objectMapper.readTree(first.snapshotJson()).has("runId")).isFalse();
        assertThat(objectMapper.readTree(first.snapshotJson()).has("stepId")).isFalse();
        assertThat(new AgentBlueprintCodec(objectMapper).deserialize(first.snapshotJson()))
                .isEqualTo(first.blueprint());
    }

    @Test
    void shouldChangeFingerprintWhenModelContractChanges() {
        AgentBlueprintCompileRequest request = new AgentBlueprintCompileRequest(
                USER_ID,
                AgentProfileKey.MANGA_DIRECTOR,
                AgentPermissionPolicy.READ_ONLY,
                null,
                Map.of()
        );

        String first = compiler(modelConfig("model-a", API_KEY_CIPHERTEXT))
                .compile(request).blueprint().fingerprint();
        String second = compiler(modelConfig("model-b", API_KEY_CIPHERTEXT))
                .compile(request).blueprint().fingerprint();

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void storyPreviewPreservesTheJsonContractWithoutSearchOrTools() {
        var config = modelConfig("model-a", API_KEY_CIPHERTEXT);
        config.setWebSearchMode(ModelWebSearchMode.AUTO);
        var key = AgentProfileKey.STORY_ANALYST;
        var profile = new AgentProfileDefinition(1, key, "剧本解析", "提取故事概述", "只输出 JSON",
                Set.of(), AgentPermissionPolicy.READ_ONLY, 1,
                new AgentModelPolicy(AgentModelSelection.USER_DEFAULT, Set.of(), Set.of())).profile(key.code(), 1);
        var request = new AgentBlueprintCompileRequest(USER_ID, key, AgentPermissionPolicy.READ_ONLY, null, Map.of());
        var result = compiler(config).compileSandbox(profile, request, 3).blueprint();
        assertThat(result.systemPrompt()).isEqualTo(profile.systemPrompt());
        assertThat(result.capabilities()).isEmpty();
        assertThat(result.maxTurns()).isOne();
        assertThat(result.model().webSearchMode()).isNull();
    }

    @Test
    void shouldRejectPermissionAboveReadOnlyProfile() {
        AgentBlueprintCompiler compiler = compiler(modelConfig("model-a", API_KEY_CIPHERTEXT));
        AgentBlueprintCompileRequest request = new AgentBlueprintCompileRequest(
                USER_ID,
                AgentProfileKey.MANGA_DIRECTOR,
                AgentPermissionPolicy.PROPOSE_CHANGES,
                null,
                Map.of()
        );

        assertThatThrownBy(() -> compiler.compile(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("权限");
    }

    @Test
    void explicitConversationModelOverridesAgentPreferenceForThisRunOnly() {
        var compiler = compiler(modelConfig("assigned", API_KEY_CIPHERTEXT));
        var selected = new AgentBlueprintCompileRequest(USER_ID, AgentProfileKey.MANGA_DIRECTOR,
                AgentPermissionPolicy.READ_ONLY, 123L, Map.of());
        var inherited = new AgentBlueprintCompileRequest(USER_ID, AgentProfileKey.MANGA_DIRECTOR,
                AgentPermissionPolicy.READ_ONLY, null, Map.of());
        assertThat(compiler.compile(selected).blueprint().model().modelName()).isEqualTo("override");
        assertThat(compiler.compile(inherited).blueprint().model().modelName()).isEqualTo("assigned");
    }

    @Test
    void shouldRejectTamperedPersistedSnapshot() {
        CompiledAgentBlueprint compiled = compiler(modelConfig("model-a", API_KEY_CIPHERTEXT))
                .compile(new AgentBlueprintCompileRequest(
                        USER_ID,
                        AgentProfileKey.MANGA_DIRECTOR,
                        AgentPermissionPolicy.READ_ONLY,
                        null,
                        Map.of()));
        String tampered = compiled.snapshotJson().replace("model-a", "model-b");

        assertThatThrownBy(() -> new AgentBlueprintCodec(objectMapper).deserialize(tampered))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("契约");
    }

    private AgentBlueprintCompiler compiler(AiProviderConfig config) {
        AgentProfile profile = new AgentProfile(
                AgentProfileKey.MANGA_DIRECTOR,
                1,
                "Director",
                "Read-only director",
                "Use only the exact read-only tool whitelist.",
                CapabilityName.projectReadCapabilities(),
                AgentPermissionPolicy.READ_ONLY,
                12
        );
        AgentProfileSource profileSource = key -> profile;
        CapabilityRegistry registry = new CapabilityRegistry(capabilities(), new InMemoryCapabilitySchemaStore(), objectMapper);
        AiProviderConfigRepository repository = mock(AiProviderConfigRepository.class);
        when(repository.findForAgent(eq(USER_ID), any())).thenReturn(Optional.of(config));
        when(repository.findOwnedById(123L, USER_ID)).thenReturn(Optional.of(modelConfig("override", API_KEY_CIPHERTEXT)));
        CreativeAgentProperties properties = new CreativeAgentProperties(
                "classpath:unused", 1, 12,
                32768);
        return new AgentBlueprintCompiler(
                profileSource,
                registry,
                repository,
                properties,
                new ModelConfigurationFingerprint(objectMapper),
                new AgentBlueprintCodec(objectMapper),
                new AgentModelProviderRegistry(List.of(new OpenAiCompatibleChatModelProvider()))
        );
    }

    private List<MangaAgentCapability> capabilities() {
        List<MangaAgentCapability> capabilities = new ArrayList<>();
        for (CapabilityName name : CapabilityName.values()) {
            CapabilityDescriptor descriptor = CapabilityContractSupport.readOnlyDescriptor(
                    objectMapper,
                    name,
                    name.code(),
                    "{\"type\":\"object\",\"properties\":{},\"additionalProperties\":false}",
                    1
            );
            capabilities.add(mockCapability(descriptor));
        }
        return capabilities;
    }

    private MangaAgentCapability mockCapability(CapabilityDescriptor descriptor) {
        MangaAgentCapability capability = mock(MangaAgentCapability.class);
        when(capability.descriptor()).thenReturn(descriptor);
        return capability;
    }

    private AiProviderConfig modelConfig(String modelName, String apiKeyCiphertext) {
        return AiProviderConfig.builder()
                .id(7L)
                .ownerUserId(USER_ID)
                .name("default-text-model")
                .providerType(AiProviderType.OPENAI_COMPATIBLE)
                .baseUrl("https://models.example.test/v1")
                .defaultModel(modelName)
                .apiKeyCiphertext(apiKeyCiphertext)
                .apiKeyHint("sk-***-test")
                .proxyType(AiProxyType.NONE)
                .enabled(true)
                .defaultConfig(true)
                .build();
    }
}
