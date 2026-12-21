package com.manga.agent.prompt;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetCorruptedException;
import com.manga.agent.prompt.PromptDraftRequest.Field;
import com.manga.dto.ProjectAssetContracts;
import com.manga.entity.ProjectAsset;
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
import java.util.Optional;

/**
 * 负责将自动触发的美术概念深化结果按基线比对安全写回项目资产表，避免覆盖并发人工修改。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class AssetConceptPersistenceService {

    private final ProjectRevisionService revisions;
    private final ProjectAssetRepository assets;
    private final PromptDraftStepReader stepReader;
    private final ProjectAssetService assetService;
    private final ChangeSetCodec codec;

    /**
     * 按已完成草稿任务标识执行幂等自动落库。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param runId 已完成的提示词草稿 Run 标识
     * @return 是否实际执行了写入
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public boolean applyRunIfApplicable(long projectId, long userId, String runId) {
        Optional<CompletedPromptDraftStep> completed = stepReader.readCompletedRoot(runId);
        if (completed.isEmpty()) {
            return false;
        }
        CompletedPromptDraftStep step = completed.orElseThrow();
        return applyWithOutcome(projectId, userId, step.snapshotJson(), step.outputContent()).persisted();
    }

    /**
     * 当单轮 {@code ASSET_PROFILE} 任务携带 {@code autoApply=true} 完成时，安全将深化后的视觉档案写回业务表，
     * 并返回明确持久化结果。JSON 解析与资格校验均在写库前完成；数据库异常及写库期业务异常直接抛出以保证事务回滚。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param snapshotJson 持久化快照 JSON
     * @param enrichedJson 经校验的 {@link ProjectAssetContracts.Fields} JSON
     * @return 明确标注是否落库及未落库原因的结果对象
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public PromptAutoApplyOutcome applyWithOutcome(Long projectId, Long userId, String snapshotJson, String enrichedJson) {
        if (projectId == null || userId == null || !StringUtils.hasText(snapshotJson) || !StringUtils.hasText(enrichedJson)) {
            return PromptAutoApplyOutcome.notPersisted("资产概念任务缺少有效上下文或输出，未自动保存。");
        }
        PromptDraftSnapshot snapshot;
        try {
            snapshot = codec.read(snapshotJson, PromptDraftSnapshot.class);
        } catch (ChangeSetCorruptedException exception) {
            log.warn("Auto-apply asset concept skipped due to invalid snapshot JSON projectId={} reason={}",
                    projectId, exception.getMessage());
            return PromptAutoApplyOutcome.notPersisted("资产概念任务上下文格式异常，未自动保存。");
        }
        if (PromptDraftMode.resolve(snapshot.mode()) != PromptDraftMode.GENERATE) {
            return PromptAutoApplyOutcome.notPersisted("当前任务不是资产概念深化模式，未自动保存。");
        }
        PromptDraftContext context = snapshot.context();
        if (context == null
                || context.field() != Field.ASSET_PROFILE
                || !Boolean.TRUE.equals(context.autoApply())
                || context.targetAssetId() == null
                || context.asset() == null
                || context.asset().fields() == null) {
            return PromptAutoApplyOutcome.notPersisted("当前任务未开启自动保存或缺少目标资产信息，未写入资产表。");
        }
        ProjectAssetContracts.Fields enriched;
        try {
            enriched = codec.read(enrichedJson, ProjectAssetContracts.Fields.class);
        } catch (ChangeSetCorruptedException exception) {
            log.warn("Auto-apply asset concept skipped due to invalid payload JSON projectId={} assetId={} reason={}",
                    projectId, context.targetAssetId(), exception.getMessage());
            return PromptAutoApplyOutcome.notPersisted("AI 返回的资产设定格式无效，未自动保存，请重试。");
        }
        return applyIfUnmodifiedWithOutcome(projectId, userId, context.targetAssetId(), context.asset().fields(), enriched);
    }

    /**
     * 当单轮 {@code ASSET_PROFILE} 任务由章节提取自动触发并完成时，自动将深化后的视觉档案写回业务表；
     * 数据解析失败在写库前安全返回 {@code false}，数据库异常或持久化业务异常直接抛出以保证事务回滚。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param snapshotJson 持久化快照 JSON
     * @param enrichedJson 经校验的 {@link ProjectAssetContracts.Fields} JSON
     * @return 是否实际执行了写入
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public boolean applyIfApplicable(Long projectId, Long userId, String snapshotJson, String enrichedJson) {
        return applyWithOutcome(projectId, userId, snapshotJson, enrichedJson).persisted();
    }

    /**
     * 在项目锁内核对资产当前字段是否仍等于提取基线；未变更时写入深化结果，已变更或已删除时返回明确未落库原因。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param assetId 目标资产主键
     * @param baseline 深化前冻结的资产字段基线
     * @param enriched 深化后的资产字段
     * @return 自动落库结果
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public PromptAutoApplyOutcome applyIfUnmodifiedWithOutcome(
            long projectId,
            long userId,
            long assetId,
            ProjectAssetContracts.Fields baseline,
            ProjectAssetContracts.Fields enriched) {
        if (baseline == null || enriched == null || !StringUtils.hasText(enriched.displayName())) {
            return PromptAutoApplyOutcome.notPersisted("AI 返回的资产设定缺少有效名称，未自动保存。");
        }
        revisions.lock(projectId, userId);
        ProjectAsset current = assets.findAsset(projectId, assetId).orElse(null);
        if (current == null) {
            return PromptAutoApplyOutcome.notPersisted("目标资产已不存在，未自动保存。");
        }
        if (!matchesBaseline(current, baseline)) {
            log.debug("Skip auto-apply asset concept because asset already updated projectId={} assetId={} name={}",
                    projectId, assetId, current.getDisplayName());
            return PromptAutoApplyOutcome.notPersisted("资产资料在生成期间已被修改，为避免覆盖你的更改未自动保存，请刷新后核对。");
        }
        ProjectAssetContracts.Fields merged = preserveExistingTopology(current, enriched);
        assetService.edit(projectId, assetId, userId, merged);
        log.info("Auto-applied enriched asset concept projectId={} assetId={} name={}",
                projectId, assetId, current.getDisplayName());
        return PromptAutoApplyOutcome.applied();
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
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public boolean applyIfUnmodified(
            long projectId,
            long userId,
            long assetId,
            ProjectAssetContracts.Fields baseline,
            ProjectAssetContracts.Fields enriched) {
        return applyIfUnmodifiedWithOutcome(projectId, userId, assetId, baseline, enriched).persisted();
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
