package com.manga.agent.changeset;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProjectAssetContracts.CreateAsset;
import com.manga.dto.ProjectAssetContracts.Fields;
import com.manga.dto.ProjectAssetContracts.SaveVisual;
import com.manga.dto.ProjectAssetContracts.ShotAssetImage;
import com.manga.entity.AssetVisual;
import com.manga.entity.AssetVisualReference;
import com.manga.entity.CreativeChangeSet;
import com.manga.entity.ProjectAsset;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardShotRepository;
import com.manga.service.ProjectAssetService;
import com.manga.service.ProjectRevisionService;
import com.manga.service.storage.GeneratedMediaFormat;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** 审批前冻结资产、图片和引用状态，批准后调用现有领域写入。 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AssetEditApprovalService {
    private final ChangeSetCodec codec;
    private final ProjectAssetService assets;
    private final ProjectAssetRepository assetRepository;
    private final StoryboardShotRepository shots;
    private final ProjectRevisionService revisions;

    /** 在当前项目锁内验证目标并生成无预览链接的审查快照。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Prepared prepare(JsonNode input, long projectId, long userId) {
        AssetEdit edit = codec.validateForTool(input, AssetEdit.class);
        revisions.lock(projectId, userId);
        if (edit.chapterId() != null) {
            revisions.chapter(projectId, edit.chapterId());
        }
        return new Prepared(edit, snapshot(projectId, edit, false));
    }

    /** 核对冻结目标后执行资产写入，与审批状态共用事务。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public ApprovalResult apply(CreativeChangeSet proposal, long userId, String comment) {
        long projectId = proposal.getProjectId();
        if (proposal.getKind() != ChangeSetKind.ASSET_EDIT || proposal.getStatus() != ChangeSetStatus.PENDING
                || proposal.getUserId() != userId) {
            throw new BusinessException(ChangeSetResponseCode.STATE_CONFLICT);
        }
        revisions.lock(projectId, userId);
        AssetEdit edit = codec.read(proposal.getPayloadJson(), AssetEdit.class);
        Snapshot before = codec.read(proposal.getBeforeJson(), Snapshot.class);
        Snapshot current;
        try {
            current = snapshot(projectId, edit, true);
        } catch (BusinessException changed) {
            // 原目标消失、图片被替换或正忙，都不应重新解析为其他资源。
            return new ApprovalResult(proposal.getChangeSetId(), ApprovalStatus.CONFLICTED, comment, List.of());
        }
        if (!Objects.equals(before, current)) {
            return new ApprovalResult(proposal.getChangeSetId(), ApprovalStatus.CONFLICTED, comment, List.of());
        }
        List<Long> ids = applyEdit(projectId, userId, proposal.getBaseProjectRevision(), edit, before);
        log.info("Creative asset edit applied projectId={} changeSetId={} action={} affected={}",
                projectId, proposal.getChangeSetId(), edit.action(), ids.size());
        return new ApprovalResult(proposal.getChangeSetId(), ApprovalStatus.APPROVED, comment, ids);
    }

    private List<Long> applyEdit(long projectId, long userId, long baseRevision, AssetEdit edit, Snapshot before) {
        return switch (edit.action()) {
            case CREATE_ASSET -> List.of(assets.create(projectId, userId,
                    new CreateAsset(edit.assetKind(), edit.chapterId(), edit.fields().merge(null))));
            case UPDATE_ASSET -> {
                assets.edit(projectId, edit.assetId(), userId, edit.fields().merge(before.fields()));
                yield List.of(edit.assetId());
            }
            case ATTACH_ASSET, DETACH_ASSET -> {
                assets.setChapterLink(projectId, edit.chapterId(), edit.assetId(), userId, edit.action() == AssetEdit.Action.ATTACH_ASSET);
                yield List.of(edit.assetId());
            }
            case SAVE_VISUAL -> List.of(assets.saveVisual(projectId, edit.assetId(), edit.visualId(), userId, edit.visual()));
            case SET_PRIMARY_VISUAL -> {
                assets.setPrimary(projectId, edit.assetId(), edit.visualId(), userId);
                yield List.of(edit.visualId());
            }
            case ADOPT_SHOT_IMAGE -> {
                assets.adoptForShot(projectId, edit.shotId(), userId, new ShotAssetImage(edit.visualId(), edit.artifactId(), baseRevision));
                yield List.of(edit.shotId());
            }
        };
    }

    private Snapshot snapshot(long projectId, AssetEdit edit, boolean lock) {
        if (edit.action() == AssetEdit.Action.CREATE_ASSET) {
            return null;
        }
        if (edit.action() == AssetEdit.Action.ADOPT_SHOT_IMAGE) {
            return shotSnapshot(projectId, edit, lock);
        }
        ProjectAsset asset = requireAsset(projectId, edit.assetId());
        String name = asset.getDisplayName();
        return switch (edit.action()) {
            case UPDATE_ASSET -> new Snapshot(name, fields(asset), null, null, null, null, null);
            case ATTACH_ASSET, DETACH_ASSET -> new Snapshot(name, null, null, null, null,
                    assetRepository.linked(edit.chapterId(), edit.assetId()), null);
            case SAVE_VISUAL -> visualEditSnapshot(projectId, edit, asset, lock);
            case SET_PRIMARY_VISUAL -> {
                AssetVisual visual = requireVisual(projectId, edit.assetId(), edit.visualId(), lock);
                if (visual.getCurrentArtifactId() == null) {
                    throw new BusinessException(ProjectAssetError.NO_ARTIFACT);
                }
                yield new Snapshot(name, null, asset.getPrimaryVisualId(), null, visual.getCurrentArtifactId(), null, null);
            }
            default -> throw new BusinessException(ChangeSetResponseCode.INVALID);
        };
    }

    private Snapshot visualEditSnapshot(long projectId, AssetEdit edit, ProjectAsset asset, boolean lock) {
        if (edit.visual().visualKind().getAssetKind() != asset.getAssetKind()) {
            throw new BusinessException(ProjectAssetError.INVALID_VISUAL);
        }
        validateReferences(edit);
        if (edit.visualId() == null) {
            return new Snapshot(asset.getDisplayName(), null, null, null, null, null, null);
        }
        AssetVisual visual = requireVisual(projectId, asset.getId(), edit.visualId(), lock);
        if (!assetRepository.busyVisualIds(projectId, List.of(visual.getId())).isEmpty()) {
            throw new BusinessException(ProjectAssetError.GENERATING, HttpStatus.CONFLICT);
        }
        var refs = assetRepository.findReferences(List.of(visual.getId())).stream().map(AssetVisualReference::getReferenceVisualId).toList();
        var settings = new SaveVisual(visual.getVisualKind(), visual.getDisplayName(), visual.getPrompt(), visual.getNegativePrompt(),
                visual.getImageWidth(), visual.getImageHeight(), visual.getProvider(), visual.getModelConfigId(), visual.getModelName(),
                refs, visual.getPromptZh(), visual.getNegativePromptZh());
        return new Snapshot(asset.getDisplayName(), null, null, settings, visual.getCurrentArtifactId(), null, null);
    }

    private Snapshot shotSnapshot(long projectId, AssetEdit edit, boolean lock) {
        var shot = shots.findByProjectAndId(projectId, edit.shotId()).orElseThrow(AssetEditApprovalService::notFound);
        AssetVisual visual = requireVisual(projectId, null, edit.visualId(), lock);
        ProjectAsset asset = requireAsset(projectId, visual.getProjectAssetId());
        if (shot.getChapterId() == null || !assetRepository.linked(shot.getChapterId(), asset.getId())) {
            throw new BusinessException(ProjectAssetError.NOT_IN_CHAPTER);
        }
        if (!Objects.equals(visual.getCurrentArtifactId(), edit.artifactId())) {
            throw new BusinessException(ProjectAssetError.VISUAL_REPLACED, HttpStatus.CONFLICT);
        }
        if (assetRepository.findArtifacts(List.of(edit.artifactId())).stream().noneMatch(artifact ->
                Objects.equals(artifact.getProjectId(), projectId) && GeneratedMediaFormat.PNG.mimeType().equals(artifact.getMediaType()))) {
            throw notFound();
        }
        return new Snapshot(asset.getDisplayName(), null, null, null, visual.getCurrentArtifactId(), true, shot.getImageArtifactId());
    }

    private void validateReferences(AssetEdit edit) {
        List<Long> refs = edit.visual().referenceVisualIds();
        if (refs == null || refs.isEmpty()) {
            return;
        }
        if (new HashSet<>(refs).size() != refs.size() || edit.visualId() != null && refs.contains(edit.visualId())) {
            throw new BusinessException(ProjectAssetError.INVALID_REFERENCE);
        }
        long count = assetRepository.findVisualIds(refs).stream()
                .filter(visual -> Objects.equals(visual.getProjectAssetId(), edit.assetId()) && visual.getCurrentArtifactId() != null).count();
        if (count != refs.size()) {
            throw new BusinessException(ProjectAssetError.INVALID_REFERENCE);
        }
    }

    private AssetVisual requireVisual(long projectId, Long assetId, long visualId, boolean lock) {
        AssetVisual visible = assetRepository.findVisual(visualId).orElseThrow(AssetEditApprovalService::notFound);
        if (assetId != null && !assetId.equals(visible.getProjectAssetId())) {
            throw notFound();
        }
        requireAsset(projectId, visible.getProjectAssetId());
        return lock ? assetRepository.lockVisual(visualId).orElseThrow(AssetEditApprovalService::notFound) : visible;
    }

    private ProjectAsset requireAsset(long projectId, long assetId) {
        return assetRepository.findAsset(projectId, assetId).orElseThrow(AssetEditApprovalService::notFound);
    }

    private Fields fields(ProjectAsset asset) {
        return new Fields(asset.getDisplayName(), asset.getOverview(), asset.getRoleLabel(), asset.getIdentityDescription(),
                asset.getAgeGroup(), asset.getAppearanceDescription(), asset.getCostumeDescription(), asset.getLocationDescription(),
                asset.getEnvironmentDescription(), asset.getLightingDescription(), asset.getMaterialDescription(),
                asset.getParentAssetId(), asset.getSpatialRelation());
    }

    private static BusinessException notFound() {
        return new BusinessException(ProjectAssetError.NOT_FOUND, HttpStatus.NOT_FOUND);
    }

    /** 已校验的领域操作和审批人可见的当前状态。 */
    public record Prepared(AssetEdit proposed, Snapshot before) { }

    /** 只包含当前目标的业务信息和需要比较的引用，避免引入预览地址。 */
    public record Snapshot(String assetName, Fields fields, Long primaryVisualId, SaveVisual visual, Long currentArtifactId,
                           Boolean chapterLinked, Long shotImageArtifactId) { }
}
