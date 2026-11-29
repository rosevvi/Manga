package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.generation.GenerationProviderKey;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.dto.ProjectAssetContracts;
import com.manga.repository.ProjectRepository;
import com.manga.service.ProjectAssetService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.stereotype.Component;

import java.util.List;

/** 读取当前项目的资产目录或已关联到指定章节的资产资料和图片项。 */
@Component
public class ListProjectAssetsCapability extends AbstractProjectReadCapability {
    private static final int DEFAULT_PAGE_SIZE = 12;
    private static final int MAX_PAGE_SIZE = 30;
    private static final String SCHEMA = """
            {"type":"object","additionalProperties":false,"properties":{
              "chapterId":{"type":"integer","minimum":1},"offset":{"type":"integer","minimum":0},
              "limit":{"type":"integer","minimum":1,"maximum":%d}}}
            """.formatted(MAX_PAGE_SIZE);

    private final ProjectAssetService assets;
    private final ChangeSetCodec codec;
    private final CapabilityDescriptor descriptor;

    /** 目录和章节详情共用既有资产服务的项目访问校验。 */
    public ListProjectAssetsCapability(ProjectRepository projects, ObjectMapper mapper,
            ProjectAssetService assets, ChangeSetCodec codec) {
        super(projects, mapper);
        this.assets = assets;
        this.codec = codec;
        descriptor = CapabilityContractSupport.readOnlyDescriptor(mapper, CapabilityName.LIST_PROJECT_ASSETS,
                "读取当前项目角色、场景和道具的 ID、类别和名称。提供 chapterId 时返回本章关联的资产资料、图片项和产物 ID。nextOffset 非空时继续分页。",
                SCHEMA, 1);
    }

    @Override
    public CapabilityDescriptor descriptor() {
        return descriptor;
    }

    /** 只返回本次查询范围及可用于后续业务工具的字段。 */
    @Override
    public CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context) {
        Query query = codec.validateForTool(command.input(), Query.class);
        long projectId = requireAccessibleProject(context).getId();
        if (query.chapterId() == null) {
            return page(query, assets.catalog(projectId, context.userId()));
        }
        List<ChapterAsset> chapter = assets.chapter(projectId, query.chapterId(), context.userId()).stream()
                .map(asset -> new ChapterAsset(asset.id(), asset.assetKind(), asset.fields(), asset.primaryVisualId(),
                        asset.visuals().stream().map(Visual::from).toList()))
                .toList();
        return page(query, chapter);
    }

    private <T> CapabilityResult page(Query query, List<T> items) {
        int offset = query.offset() == null ? 0 : query.offset();
        int limit = query.limit() == null ? DEFAULT_PAGE_SIZE : query.limit();
        int from = Math.min(offset, items.size());
        int end = from + Math.min(limit, items.size() - from);
        String scope = query.chapterId() == null ? "当前项目" : "章节 #" + query.chapterId();
        return result(new Page<>(query.chapterId(), items.subList(from, end), items.size(),
                end < items.size() ? end : null), new CapabilitySummary(scope, items.size() + " 项资产"));
    }

    private record Query(@Positive Long chapterId, @PositiveOrZero Integer offset,
            @Positive @Max(MAX_PAGE_SIZE) Integer limit) { }

    /** 项目目录或章节详情的当前一页。 */
    private record Page<T>(Long chapterId, List<T> items, int total, Integer nextOffset) { }

    /** 章节中复用的项目资产及当前视觉设定。 */
    private record ChapterAsset(long id, ProjectAssetKind assetKind, ProjectAssetContracts.Fields fields,
            Long primaryVisualId, List<Visual> visuals) { }

    /** 图片项只提供业务标识和生成设置，临时预览地址留在浏览器。 */
    private record Visual(long id, AssetVisualKind visualKind, String displayName, String prompt, String negativePrompt,
            Integer imageWidth, Integer imageHeight, GenerationProviderKey provider, Long modelConfigId, String modelName,
            List<Long> referenceVisualIds, Long currentArtifactId, boolean busy) {
        private static Visual from(ProjectAssetContracts.Visual visual) {
            return new Visual(visual.id(), visual.visualKind(), visual.displayName(), visual.prompt(), visual.negativePrompt(),
                    visual.imageWidth(), visual.imageHeight(), visual.provider(), visual.modelConfigId(), visual.modelName(),
                    visual.referenceVisualIds(), visual.currentArtifactId(), visual.busy());
        }
    }
}
