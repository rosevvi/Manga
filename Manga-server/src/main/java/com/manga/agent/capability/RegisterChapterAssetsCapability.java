package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.ChapterAssetExtraction;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import org.springframework.stereotype.Component;

/** 工具输入只包含识别结果，写入目标完全来自 Run。 */
@Component
public class RegisterChapterAssetsCapability implements MangaAgentCapability {
    private final ChapterAssetExtraction extraction;
    private final ChangeSetCodec codec;
    private final ObjectMapper mapper;
    private final CapabilityDescriptor descriptor;

    public RegisterChapterAssetsCapability(
            ChapterAssetExtraction extraction,
            ChangeSetCodec codec,
            ObjectMapper mapper) {
        this.extraction = extraction;
        this.codec = codec;
        this.mapper = mapper;
        String description = "一次提交整章摘要和全部资产。角色、场景、道具分别使用对应字段。有明确匹配时填 existingAssetId，已有资料会保留。";
        var schema = CapabilityContractSupport.readOnlyResourceDescriptor(mapper, CapabilityName.REGISTER_CHAPTER_ASSETS, description, 1);
        descriptor = schema.withPolicy(false, false, AgentPermissionPolicy.AUTOMATION);
    }

    /** 返回工具描述符。 */
    @Override
    public CapabilityDescriptor descriptor() {
        return descriptor;
    }

    /** 登记章节资产并返回提交结果。 */
    @Override
    public CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context) {
        var input = codec.validateForTool(command.input(), ChapterAssetExtraction.Submission.class);
        String summary = extraction.register(context, input);
        return new CapabilityResult(mapper.valueToTree(summary), new CapabilitySummary("章节资产", summary));
    }
}
