package com.manga.agent.harness;

import com.manga.agent.blueprint.AgentBlueprint;
import com.manga.agent.blueprint.AgentBlueprintPreflight;
import com.manga.agent.model.AgentModelFactory;
import com.manga.agent.model.OwnedChatModel;
import com.manga.agent.operations.MeteredModelFactory;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.agent.capability.AgentRuntimeContext;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.harness.agent.HarnessAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * 按已预检 Blueprint 创建只含读取及提案白名单能力的受控 Kernel。
 */
@Component
@RequiredArgsConstructor
public class MangaHarnessFactory {

    /** AgentScope 中用于诊断的通用执行描述，不携带用户内容。 */
    private static final String AGENT_DESCRIPTION = "Manga creative agent with frozen capabilities";

    private final AgentBlueprintPreflight blueprintPreflight;
    private final AgentModelFactory modelFactory;
    private final CapabilityToolkitFactory toolkitFactory;
    private final AgentStateStore stateStore;
    private final MeteredModelFactory meteredModels;
    private final CreativeActivityProperties activityProperties;

    /**
     * 先完成配置契约预检，再创建模型和 Toolkit；中途失败时立即关闭已创建资源。
     */
    public AgentKernel createKernel(AgentBlueprint blueprint) {
        blueprintPreflight.validate(blueprint);
        OwnedChatModel model = modelFactory.create(blueprint.model());
        Toolkit toolkit = null;
        try {
            toolkit = toolkitFactory.create(blueprint);
            Toolkit stableToolkit = toolkit;
            HarnessProvider provider = context -> {
                InvocationActivity activity = new InvocationActivity(activityProperties.maxNoProgressTurns());
                Toolkit invocationToolkit = toolkitFactory.create(blueprint, activity);
                try {
                    return new AgentScopeHarnessLease(buildHarness(blueprint, model, invocationToolkit, context, activity), context);
                } catch (RuntimeException | Error failure) {
                    invocationToolkit.closeMcpClients();
                    throw failure;
                }
            };
            return new AgentKernel(blueprint, model, stableToolkit, provider);
        } catch (RuntimeException | Error exception) {
            if (Objects.nonNull(toolkit)) {
                toolkit.closeMcpClients();
            }
            model.close();
            throw exception;
        }
    }

    /** 创建禁用文件、Shell、Web、动态 Skill 和 SubAgent 的隔离 Harness。 */
    private HarnessAgent buildHarness(
            AgentBlueprint blueprint,
            OwnedChatModel model,
            Toolkit toolkit,
            AgentRuntimeContext context, InvocationActivity activity) {
        var builder = HarnessAgent.builder()
                .agentId(blueprint.kernelKey().value())
                .name(blueprint.profileId())
                .description(AGENT_DESCRIPTION)
                .sysPrompt(blueprint.systemPrompt())
                .model(meteredModels.wrap(model.model(), blueprint, context, activity))
                .toolkit(toolkit)
                .permissionContext(MangaToolPermissionPolicy.forBlueprint(blueprint))
                .stateStore(stateStore)
                .maxIters(blueprint.maxTurns())
                .compaction(AgentCompactionPolicy.forContextWindow(blueprint.model().contextWindow()))
                .disableToolResultEviction()
                .disableFilesystemTools()
                .disableShellTool()
                .disableWebTools()
                .disableMemoryTools()
                .disableMemoryHooks()
                .disableTranscript()
                .disableWorkspaceContext()
                .disableAtPathExpansion()
                .disableSubagents()
                .disableDynamicSubagents()
                .disableDynamicSkills()
                .disableDefaultWorkspaceSkills()
                .disableToolsConfig();
        if (blueprint.profileKey() == AgentProfileKey.PROMPT_DESIGNER) {
            // 字段草稿携带本次表单素材，不需要会话历史或额外的压缩调用。
            builder.disableCompaction().disableSessionPersistence().enableAgentTracingLog(false);
        }
        return builder.build();
    }
}
