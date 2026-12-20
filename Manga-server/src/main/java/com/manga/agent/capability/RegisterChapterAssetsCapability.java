package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.AssetConceptEnrichmentService;
import com.manga.agent.application.ChapterAssetExtraction;
import com.manga.agent.application.WorldVisualBibleOrchestrationService;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** 工具输入只包含识别结果，写入目标完全来自 Run；事务提交后自动触发新资产美术概念深化与项目世界美术圣经增量更新。 */
@Component
public class RegisterChapterAssetsCapability implements MangaAgentCapability {
    private final ChapterAssetExtraction extraction;
    private final ChangeSetCodec codec;
    private final ObjectMapper mapper;
    private final AssetConceptEnrichmentService conceptEnrichment;
    private final WorldVisualBibleOrchestrationService worldVisualBibleOrchestration;
    private final CapabilityDescriptor descriptor;

    /** 构造生产环境使用的章节资产登记能力（包含自动概念深化与世界美术圣经增量编排）。 */
    @Autowired
    public RegisterChapterAssetsCapability(
            ChapterAssetExtraction extraction,
            ChangeSetCodec codec,
            ObjectMapper mapper,
            AssetConceptEnrichmentService conceptEnrichment,
            WorldVisualBibleOrchestrationService worldVisualBibleOrchestration) {
        this.extraction = extraction;
        this.codec = codec;
        this.mapper = mapper;
        this.conceptEnrichment = conceptEnrichment;
        this.worldVisualBibleOrchestration = worldVisualBibleOrchestration;
        String description = "一次提交整章摘要和全部资产。角色、场景、道具分别使用对应字段。有明确匹配时填 existingAssetId，已有资料会保留。";
        var schema = CapabilityContractSupport.readOnlyResourceDescriptor(mapper, CapabilityName.REGISTER_CHAPTER_ASSETS, description, 1);
        descriptor = schema.withPolicy(false, false, AgentPermissionPolicy.AUTOMATION);
    }

    /** 兼容未注入世界美术圣经编排服务的单元测试构造。 */
    public RegisterChapterAssetsCapability(
            ChapterAssetExtraction extraction,
            ChangeSetCodec codec,
            ObjectMapper mapper,
            AssetConceptEnrichmentService conceptEnrichment) {
        this(extraction, codec, mapper, conceptEnrichment, null);
    }

    /** 兼容未注入自动深化服务的既有单元测试构造。 */
    public RegisterChapterAssetsCapability(ChapterAssetExtraction extraction, ChangeSetCodec codec, ObjectMapper mapper) {
        this(extraction, codec, mapper, null, null);
    }

    /** 返回工具描述符。 */
    @Override
    public CapabilityDescriptor descriptor() {
        return descriptor;
    }

    /** 提交章节资产登记，并在事务外依次触发新资产美术概念深化与世界美术圣经增量更新。 */
    @Override
    public CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context) {
        var input = codec.validateForTool(command.input(), ChapterAssetExtraction.Submission.class);
        ChapterAssetExtraction.RegistrationReceipt receipt = extraction.registerDetailed(context, input);
        String summary = receipt.summary();
        boolean hasNewAssets = !receipt.newlyCreatedAssetIds().isEmpty();
        if (conceptEnrichment != null && hasNewAssets) {
            int enriched = conceptEnrichment.enrichNewlyCreated(
                    receipt.projectId(),
                    receipt.chapterId(),
                    receipt.userId(),
                    receipt.newlyCreatedAssetIds(),
                    context.deadline(),
                    context.runId());
            if (enriched > 0) {
                summary = summary + "（已由美术概念设计师深化 " + enriched + " 项新资产设定）";
            }
        }
        if (worldVisualBibleOrchestration != null) {
            boolean bibleUpdated = worldVisualBibleOrchestration.refreshAfterChapterExtraction(
                    receipt.projectId(),
                    receipt.chapterId(),
                    receipt.userId(),
                    hasNewAssets,
                    context.deadline(),
                    context.runId());
            if (bibleUpdated) {
                summary = summary + "，已同步更新《世界美术圣经》与场景空间拓扑";
            }
        }
        return new CapabilityResult(mapper.valueToTree(summary), new CapabilitySummary("章节资产", summary));
    }
}
