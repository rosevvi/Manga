package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.generation.ImageGenerationConfigService;
import com.manga.repository.ProjectRepository;
import org.springframework.stereotype.Component;

/** 允许当前项目的助手选择认证用户已经配置的生成模型。 */
@Component
public class ListGenerationOptionsCapability extends AbstractProjectReadCapability {

    private final ImageGenerationConfigService imageConfigs;
    private final CapabilityDescriptor descriptor;

    /** 复用图片生成入口的可用模型诊断规则。 */
    public ListGenerationOptionsCapability(ProjectRepository projects, ObjectMapper mapper,
            ImageGenerationConfigService imageConfigs) {
        super(projects, mapper);
        this.imageConfigs = imageConfigs;
        descriptor = CapabilityContractSupport.readOnlyResourceDescriptor(mapper, CapabilityName.LIST_GENERATION_OPTIONS,
                "列出当前用户启用的图片生成配置。返回可用于生成提案的配置 ID、供应商、模型和图片支持尺寸。FAKE 仅用于流程验证。", 1);
    }

    @Override
    public CapabilityDescriptor descriptor() {
        return descriptor;
    }

    /** 生成模型查询仅向模型提供浏览器用于选择模型的同一最小投影。 */
    @Override
    public CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context) {
        requireAccessibleProject(context);
        var images = imageConfigs.options(context.userId());
        return result(images,
                new CapabilitySummary("生成模型配置", images.size() + " 个图片选项"));
    }
}
