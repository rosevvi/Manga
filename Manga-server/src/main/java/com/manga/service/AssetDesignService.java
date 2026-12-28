package com.manga.service;

import com.manga.dto.AssetDesignInput;
import com.manga.dto.AssetDesignResult;
import com.manga.dto.AssetIdentity;
import com.manga.dto.AssetRecognition;
import com.manga.dto.AssetVariantEdit;
import com.manga.dto.AssetVariantView;
import com.manga.entity.AssetVariant;
import com.manga.entity.StoryChapter;
import com.manga.repository.ProjectAssetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import static com.manga.common.exception.BusinessException.conflict;
import static com.manga.entity.AssetVariant.BASE;
import static org.springframework.util.StringUtils.hasText;

/** 识别提交、增量生成与人工编辑共享同一份形态设定，均不触碰已有图片。 */
@Service
@RequiredArgsConstructor
public class AssetDesignService {
    private final ProjectService projects;
    private final ProjectRevisionService revisions;
    private final StoryWorkspace workspace;
    private final ProjectAssetService assets;
    private final ProjectAssetRepository repository;
    private final AssetVariants variants;
    private final AssetIdentification identification;

    @Transactional(readOnly = true)
    public List<AssetIdentity> catalog(long projectId, long userId) {
        projects.requireAccessibleProject(projectId, userId);
        var all = repository.findProject(projectId);
        var states = variants.group(all);
        return all.stream().map(asset -> new AssetIdentity(asset.getId(), asset.getAssetKind(), asset.getDisplayName(),
                variants.aliases(asset), asset.getSceneRealityType(), states.getOrDefault(asset.getId(), List.of())
                .stream().map(AssetVariant::getStateName).toList())).toList();
    }

    @Transactional
    public int identify(long projectId, long chapterId, long userId, long expectedVersion, AssetRecognition result) {
        var work = current(projectId, chapterId, userId, expectedVersion);
        AssetSource source;
        if ("ORIGINAL".equals(work.getProductionMode())) {
            var raw = revisions.chapter(projectId, chapterId);
            source = new AssetSource(work.getSourceRevision(), null, null, raw.getRawContent());
        } else {
            var edition = workspace.edition(work);
            if (!workspace.current(work, edition)) throw conflict("原文已更新，请先更新制作稿");
            source = new AssetSource(work.getSourceRevision(), edition.getId(), workspace.script(edition), null);
        }
        return identification.apply(projectId, chapterId, userId, source, result);
    }

    /** 只处理本章出场且尚无设定的形态。常态发布后重查即可获得最新的共用外观。 */
    @Transactional(readOnly = true)
    public List<AssetDesignInput> pending(long projectId, long chapterId, long userId) {
        projects.requireOwnedProject(projectId, userId);
        if (workspace.require(chapterId).getProjectId() != projectId) throw conflict("章节不属于当前项目");
        var sources = variants.evidence(chapterId);
        var chapter = repository.findProjectAssetsByIds(projectId, sources.keySet());
        var states = variants.group(chapter);
        var queue = new ArrayList<AssetDesignInput>();
        for (var asset : chapter) {
            var evidence = sources.get(asset.getId());
            var forms = states.getOrDefault(asset.getId(), List.of());
            String base = forms.stream().filter(form -> BASE.equals(form.getStateName())).findFirst()
                    .map(AssetVariant::getDescription).orElse("");
            for (var state : forms) {
                if (state.isEdited() || hasText(state.getDescription()) || !evidence.variantIds().contains(state.getId())) continue;
                queue.add(new AssetDesignInput(asset.getId(), state.getId(), state.getRevision(), asset.getAssetKind(),
                        asset.getDisplayName(), asset.getSceneRealityType(), assets.fields(asset), variants.aliases(asset),
                        evidence.sourceClues(), evidence.occurrences(), state.getStateName(), state.getClue(),
                        state.getRelationText(), state.getActions(), base));
            }
        }
        queue.sort(Comparator.comparing(input -> !BASE.equals(input.stateName())));
        return queue;
    }

    @Transactional
    public void publish(long projectId, long chapterId, long userId, long expectedVersion,
                        AssetDesignInput input, AssetDesignResult result) {
        current(projectId, chapterId, userId, expectedVersion);
        assets.requireAsset(projectId, input.assetId());
        if (!repository.linked(chapterId, input.assetId())) return;
        var state = variants.require(input.assetId(), input.variantId());
        if (state.isEdited() || hasText(state.getDescription()) || state.getRevision() != input.revision()) return;
        if (result == null || !hasText(result.description())) throw conflict("模型未返回形态视觉设定");
        variants.save(state, result.description(), result.anchors(), false);
    }

    @Transactional
    public AssetVariantView edit(long projectId, long assetId, long variantId, long userId, AssetVariantEdit edit) {
        projects.requireOwnedProject(projectId, userId);
        assets.requireAsset(projectId, assetId);
        var state = variants.require(assetId, variantId);
        if (state.getRevision() != edit.expectedRevision()) throw conflict("形态设定已更新，请刷新后重试");
        if (edit.relation() != null) state.setRelationText(edit.relation().strip());
        if (edit.actions() != null) state.setActions(edit.actions().strip());
        var anchors = Objects.requireNonNullElseGet(edit.anchors(), () -> variants.view(state).anchors());
        variants.save(state, edit.description(), anchors, true);
        return variants.view(state);
    }

    private StoryChapter current(long projectId, long chapterId, long userId, long expectedVersion) {
        projects.requireOwnedProject(projectId, userId);
        var work = workspace.require(chapterId);
        if (work.getProjectId() != projectId || work.getVersion() != expectedVersion || !workspace.ready(work))
            throw conflict("制作稿已变更，请重新识别资产");
        return work;
    }
}
