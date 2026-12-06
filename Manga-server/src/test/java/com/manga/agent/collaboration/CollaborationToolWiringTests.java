package com.manga.agent.collaboration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.manga.agent.blueprint.AgentBlueprint;
import com.manga.agent.blueprint.AgentBlueprintCodec;
import com.manga.agent.blueprint.AgentKernelKey;
import com.manga.agent.blueprint.ModelSnapshot;
import com.manga.agent.capability.CapabilityName;
import com.manga.agent.capability.CapabilityRegistry;
import com.manga.agent.capability.CapabilitySchemaManagementService;
import com.manga.agent.capability.CapabilitySchemaStore;
import com.manga.agent.capability.InMemoryCapabilitySchemaStore;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.profile.AgentProfile;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.agent.profile.AgentProfileSource;
import com.manga.common.enums.AiProviderType;
import com.manga.repository.CreativeChangeSetRepository;
import com.manga.repository.CreativeGraphRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 验证协作工具和 Worker 编译器可同时创建，并共用发布后的 Schema。 */
class CollaborationToolWiringTests {

    @Test
    void registryAndDelegationCanStartAndBothWorkerFactoriesUsePublishedSchema() {
        new ApplicationContextRunner()
                .withUserConfiguration(CapabilityRegistry.class, CapabilitySchemaManagementService.class,
                        CollaborationToolContract.class, DelegateCreativePlanCapability.class,
                        ReadDelegatedResultCapability.class, SubmitCreativeStepResultCapability.class,
                        CreativeDelegationService.class, WorkerBlueprintFactory.class, DynamicAgentBlueprintFactory.class,
                        AgentBlueprintCodec.class)
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withBean(CapabilitySchemaStore.class, InMemoryCapabilitySchemaStore::new)
                .withBean(AgentProfileSource.class, this::workerProfiles)
                .withBean(CreativeRunRepository.class, () -> mock(CreativeRunRepository.class))
                .withBean(CreativeStepRepository.class, () -> mock(CreativeStepRepository.class))
                .withBean(CreativeGraphRepository.class, () -> mock(CreativeGraphRepository.class))
                .withBean(CreativeChangeSetRepository.class, () -> mock(CreativeChangeSetRepository.class))
                .withBean(ChangeSetCodec.class, () -> mock(ChangeSetCodec.class))
                .withBean(CreativeRunBudgetService.class, () -> mock(CreativeRunBudgetService.class))
                .withBean(CreativeStepResultService.class, () -> mock(CreativeStepResultService.class))
                .withBean(CollaborationProperties.class, () -> mock(CollaborationProperties.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    CapabilitySchemaManagementService schemas = context.getBean(CapabilitySchemaManagementService.class);
                    String tool = CapabilityName.READ_DELEGATED_RESULT.code();
                    var original = schemas.current(tool);
                    var updatedSchema = original.inputSchema().deepCopy();
                    ((ObjectNode) updatedSchema.at("/properties/stepId")).put("maxLength", 30);
                    var published = schemas.publish(tool, updatedSchema, "\"" + original.manifest().schemaSha256() + "\"");
                    assertThat(published.manifest()).isNotEqualTo(original.manifest());

                    var parent = parentBlueprint();
                    var worker = context.getBean(WorkerBlueprintFactory.class).freeze(AgentProfileKey.SCRIPT_PARSER, parent);
                    var dynamic = context.getBean(DynamicAgentBlueprintFactory.class).freeze(
                            new DynamicAgentRequest("章节分析", "分析章节结构", AgentProfileKey.SCRIPT_PARSER, "整理章节结构", Set.of(), 3),
                            parent, new DynamicAgentRunBudget(6, 4, 64, 8, 18000, 0));
                    assertThat(worker.capabilities()).contains(published.manifest()).doesNotContain(original.manifest());
                    assertThat(dynamic.capabilities()).contains(published.manifest()).doesNotContain(original.manifest());

                    var registry = context.getBean(CapabilityRegistry.class);
                    assertThat(registry.require(original.manifest()).descriptor().inputSchema()).isEqualTo(original.inputSchema());
                });
    }

    private AgentProfileSource workerProfiles() {
        var profiles = mock(AgentProfileSource.class);
        when(profiles.require(AgentProfileKey.SCRIPT_PARSER.code())).thenReturn(
                new AgentProfile(AgentProfileKey.SCRIPT_PARSER, 1, "剧本解析师", "解析章节",
                        "整理章节结构", Set.of(), AgentPermissionPolicy.READ_ONLY, 5));
        return profiles;
    }

    private AgentBlueprint parentBlueprint() {
        var model = new ModelSnapshot(1, AiProviderType.OPENAI, "https://example.test/v1", "test-model", "test", 8192);
        return new AgentBlueprint(new AgentKernelKey("parent"), AgentProfileKey.MANGA_DIRECTOR, 1,
                model, "规划创作任务", Map.of(), List.of(), AgentPermissionPolicy.PROPOSE_CHANGES, 8, "parent");
    }
}
