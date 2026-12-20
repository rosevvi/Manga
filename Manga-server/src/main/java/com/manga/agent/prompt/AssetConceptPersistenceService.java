package com.manga.agent.prompt;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.execution.AgentStepResult;
import com.manga.agent.prompt.PromptDraftRequest.Field;
import com.manga.dto.ProjectAssetContracts;
import com.manga.entity.CreativeStep;
import com.manga.entity.ProjectAsset;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.ProjectAssetRepository;
import com.manga.service.ProjectAssetService;
import com.manga.service.ProjectRevisionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Objects;

/**
 * 负责将章节资产提取触发的自动美术概念深化结果（{@code autoApply=true}）在步骤完成后安全写回 {@code manga_project_asset}：
 * 在项目锁内比对当前资产档案是否仍与冻结基线一致，确保幂等写入且绝不覆盖用户并发进行的手动精修。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class AssetConceptPersistenceService {

    /** 项目版本锁服务。 */
    private final ProjectRevisionService revisions;
    /** 项目资产仓储。 */
    private final ProjectAssetRepository assets;
    /** 创作步骤仓储（用于同步等待线程按 runId 幂等兜底落库，消除与步骤执行线程的微秒级竞态）。 */
    private final CreativeStepRepository steps;
    /** 项目资产编辑服务。 */
    private final ProjectAssetService assetService;
    /** JSON 编解码器。 */
    private final ChangeSetCodec codec;

    /**
     * 按已完成草稿任务标识执行幂等自动落库（供同步等待方在返回前确保结果已落盘，与步骤执行器互斥去重）。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param runId 已完成的提示词草稿 Run 标识
     * @return 是否实际执行了写入
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean applyRunIfApplicable(long projectId, long userId, String runId) {
        if (!StringUtils.hasText(runId)) {
            return false;
        }
        CreativeStep root = steps.findByRunId(runId).stream()
                .filter(step -> step.getParentStepId() == null)
                .findFirst()
                .orElse(null);
        if (root == null || !StringUtils.hasText(root.getInputJson()) || !StringUtils.hasText(root.getOutputJson())) {
            return false;
        }
        try {
            CreativeStepInput input = codec.read(root.getInputJson(), CreativeStepInput.class);
            AgentStepResult output = codec.read(root.getOutputJson(), AgentStepResult.class);
            return applyIfApplicable(projectId, userId, input.instruction(), output.content());
        } catch (RuntimeException exception) {
            log.warn("Auto-apply asset concept by runId skipped projectId={} runId={} reason={}",
                    projectId, runId, exception.getMessage());
            return false;
        }
    }

    /**
     * 当单轮 {@code ASSET_PROFILE} 任务由章节提取自动触发并完成时，自动将深化后的视觉档案写回业务表。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param snapshotJson 持久化快照 JSON
     * @param enrichedJson 经校验的 {@link ProjectAssetContracts.Fields} JSON
     * @return 是否实际执行了写入
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean applyIfApplicable(Long projectId, Long userId, String snapshotJson, String enrichedJson) {
        if (projectId == null || userId == null || !StringUtils.hasText(snapshotJson) || !StringUtils.hasText(enrichedJson)) {
            return false;
        }
        try {
            PromptDraftSnapshot snapshot = codec.read(snapshotJson, PromptDraftSnapshot.class);
            if (PromptDraftMode.resolve(snapshot.mode()) != PromptDraftMode.GENERATE) {
                return false;
            }
            PromptDraftContext context = snapshot.context();
            if (context == null
                    || context.field() != Field.ASSET_PROFILE
                    || !Boolean.TRUE.equals(context.autoApply())
                    || context.targetAssetId() == null
                    || context.asset() == null
                    || context.asset().fields() == null) {
                return false;
            }
            ProjectAssetContracts.Fields enriched = codec.read(enrichedJson, ProjectAssetContracts.Fields.class);
            return applyIfUnmodified(projectId, userId, context.targetAssetId(), context.asset().fields(), enriched);
        } catch (RuntimeException exception) {
            log.warn("Auto-apply asset concept skipped due to unexpected error projectId={} reason={}",
                    projectId, exception.getMessage());
            return false;
        }
    }

    /**
     * 在项目锁内核对资产当前字段是否仍等于提取基线；未变更时写入深化结果，已变更或已写入时幂等跳过。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param assetId 目标资产主键
     * @param baseline 深化前冻结的资产字段基线
     * @param enriched 深化后的资产字段
     * @return 是否实际落库写入
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean applyIfUnmodified(
            long projectId,
            long userId,
            long assetId,
            ProjectAssetContracts.Fields baseline,
            ProjectAssetContracts.Fields enriched) {
        if (baseline == null || enriched == null || !StringUtils.hasText(enriched.displayName())) {
            return false;
        }
        revisions.lock(projectId, userId);
        ProjectAsset current = assets.findAsset(projectId, assetId).orElse(null);
        if (current == null) {
            return false;
        }
        if (!matchesBaseline(current, baseline)) {
            log.debug("Skip auto-apply asset concept because asset already updated projectId={} assetId={} name={}",
                    projectId, assetId, current.getDisplayName());
            return false;
        }
        ProjectAssetContracts.Fields merged = preserveExistingTopology(current, enriched);
        assetService.edit(projectId, assetId, userId, merged);
        log.info("Auto-applied enriched asset concept projectId={} assetId={} name={}",
                projectId, assetId, current.getDisplayName());
        return true;
    }

    /** 保留数据库中已维护的场景母子归属与空间方位，防止概念深化覆盖拓扑设定。 */
    private static ProjectAssetContracts.Fields preserveExistingTopology(
            ProjectAsset current,
            ProjectAssetContracts.Fields enriched) {
        Long parentId = enriched.parentAssetId() != null ? enriched.parentAssetId() : current.getParentAssetId();
        String relation = StringUtils.hasText(enriched.spatialRelation())
                ? enriched.spatialRelation()
                : current.getSpatialRelation();
        return new ProjectAssetContracts.Fields(
                enriched.displayName(),
                enriched.overview(),
                enriched.roleLabel(),
                enriched.identityDescription(),
                enriched.ageGroup(),
                enriched.appearanceDescription(),
                enriched.costumeDescription(),
                enriched.locationDescription(),
                enriched.environmentDescription(),
                enriched.lightingDescription(),
                enriched.materialDescription(),
                parentId,
                relation);
    }

    /** 比较数据库当前资产字段与冻结基线是否完全一致（忽略首尾空白与 null/空串差异）。 */
    private static boolean matchesBaseline(ProjectAsset current, ProjectAssetContracts.Fields baseline) {
        return same(current.getDisplayName(), baseline.displayName())
                && same(current.getOverview(), baseline.overview())
                && same(current.getRoleLabel(), baseline.roleLabel())
                && same(current.getIdentityDescription(), baseline.identityDescription())
                && same(current.getAgeGroup(), baseline.ageGroup())
                && same(current.getAppearanceDescription(), baseline.appearanceDescription())
                && same(current.getCostumeDescription(), baseline.costumeDescription())
                && same(current.getLocationDescription(), baseline.locationDescription())
                && same(current.getEnvironmentDescription(), baseline.environmentDescription())
                && same(current.getLightingDescription(), baseline.lightingDescription())
                && same(current.getMaterialDescription(), baseline.materialDescription());
    }

    private static boolean same(String left, String right) {
        String a = left == null ? "" : left.strip();
        String b = right == null ? "" : right.strip();
        return Objects.equals(a, b);
    }
}
