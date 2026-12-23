package com.manga.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.manga.agent.domain.SystemActor;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.entity.AssetVisual;
import com.manga.entity.AssetVisualReference;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ScriptChapterAssetRef;
import com.manga.mapper.AssetVisualMapper;
import com.manga.mapper.AssetVisualReferenceMapper;
import com.manga.mapper.CreativeArtifactMapper;
import com.manga.mapper.ProjectAssetMapper;
import com.manga.mapper.ScriptChapterAssetRefMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** 批量读取资产、图片项和引用，所有领域写入由服务统一控制。 */
@Repository
@RequiredArgsConstructor
public class ProjectAssetRepository {
    private final ProjectAssetMapper assets;
    private final ScriptChapterAssetRefMapper chapters;
    private final AssetVisualMapper visuals;
    private final AssetVisualReferenceMapper references;
    private final CreativeArtifactMapper artifacts;

    public Optional<ProjectAsset> findAsset(long projectId, long assetId) {
        return Optional.ofNullable(assets.selectOne(Wrappers.<ProjectAsset>lambdaQuery()
                .eq(ProjectAsset::getProjectId, projectId).eq(ProjectAsset::getId, assetId)));
    }

    public List<ProjectAsset> findProject(long projectId) {
        return assets.selectList(Wrappers.<ProjectAsset>lambdaQuery()
                .eq(ProjectAsset::getProjectId, projectId).orderByAsc(ProjectAsset::getId));
    }

    /** 按项目与主键列表批量查询资产，用于跨资产参考归属校验与拓扑构建。 */
    public List<ProjectAsset> findProjectAssetsByIds(long projectId, Collection<Long> assetIds) {
        return assetIds == null || assetIds.isEmpty() ? List.of() : assets.findByProjectAndIds(projectId, assetIds);
    }

    /** 按项目与资产类别查询资产列表（如单表读取项目全部场景）。 */
    public List<ProjectAsset> findProjectByKind(long projectId, ProjectAssetKind kind) {
        return assets.findByProjectAndKind(projectId, kind);
    }

    /** 更新指定场景的归属母场景指针与空间方位描述。 */
    public int updateSceneTopology(long projectId, long assetId, Long parentAssetId, String spatialRelation, String actor) {
        return assets.updateSceneTopology(projectId, assetId, parentAssetId, spatialRelation, actor);
    }

    /** 清空指向指定母场景的全部子场景归属关系。 */
    public int clearParentAssetReferences(long projectId, long parentAssetId, String actor) {
        return assets.clearParentAssetReferences(projectId, parentAssetId, actor);
    }

    /** 更新场景资产的可站位槽位表 JSON。 */
    public int updateSpatialSlots(long projectId, long assetId, String spatialSlotsJson, String actor) {
        return assets.updateSpatialSlots(projectId, assetId, spatialSlotsJson, actor);
    }

    /** 更新角色资产的固定音色档案 JSON。 */
    public int updateVoiceProfile(long projectId, long assetId, String voiceProfileJson, String actor) {
        return assets.updateVoiceProfile(projectId, assetId, voiceProfileJson, actor);
    }

    /** 更新资产视觉项的多态衣橱/状态变体标签。 */
    public int updateVisualVariantTag(long visualId, String variantTag, String actor) {
        return visuals.updateVariantTag(visualId, variantTag, actor);
    }

    public List<ProjectAsset> findChapter(long projectId, long chapterId) {
        var ids = chapters.selectList(Wrappers.<ScriptChapterAssetRef>lambdaQuery()
                .eq(ScriptChapterAssetRef::getChapterId, chapterId)).stream().map(ScriptChapterAssetRef::getProjectAssetId).toList();
        return ids.isEmpty() ? List.of() : assets.selectList(Wrappers.<ProjectAsset>lambdaQuery()
                .eq(ProjectAsset::getProjectId, projectId).in(ProjectAsset::getId, ids).orderByAsc(ProjectAsset::getId));
    }

    /** 一次读取当前章的引用，批量登记只追加缺少的关系。 */
    public List<Long> chapterAssetIds(long chapterId) {
        return chapters.selectList(Wrappers.<ScriptChapterAssetRef>lambdaQuery()
                .select(ScriptChapterAssetRef::getProjectAssetId).eq(ScriptChapterAssetRef::getChapterId, chapterId))
                .stream().map(ScriptChapterAssetRef::getProjectAssetId).toList();
    }

    /** 批量读取项目内多个章节的资产引用，用于项目概览聚合。 */
    public List<ScriptChapterAssetRef> findChapterLinks(Collection<Long> chapterIds) {
        return chapterIds.isEmpty() ? List.of() : chapters.selectList(Wrappers.<ScriptChapterAssetRef>lambdaQuery()
                .select(ScriptChapterAssetRef::getChapterId, ScriptChapterAssetRef::getProjectAssetId)
                .in(ScriptChapterAssetRef::getChapterId, chapterIds));
    }

    public void linkAll(List<ScriptChapterAssetRef> links) {
        if (!links.isEmpty()) chapters.insert(links);
    }

    public void insertAsset(ProjectAsset asset) { assets.insert(asset); }
    public void updateAsset(ProjectAsset asset) { assets.updateById(asset); }

    public boolean linked(long chapterId, long assetId) { return chapters.exists(chapterLink(chapterId, assetId)); }
    public void link(ScriptChapterAssetRef relation) { chapters.insert(relation); }
    public void unlink(long chapterId, long assetId) { chapters.delete(chapterLink(chapterId, assetId)); }

    private LambdaQueryWrapper<ScriptChapterAssetRef> chapterLink(long chapterId, long assetId) {
        return Wrappers.<ScriptChapterAssetRef>lambdaQuery().eq(ScriptChapterAssetRef::getChapterId, chapterId)
                .eq(ScriptChapterAssetRef::getProjectAssetId, assetId);
    }

    public List<AssetVisual> findVisuals(Collection<Long> assetIds) {
        return assetIds.isEmpty() ? List.of() : visuals.selectList(Wrappers.<AssetVisual>lambdaQuery()
                .in(AssetVisual::getProjectAssetId, assetIds).orderByAsc(AssetVisual::getId));
    }

    public List<AssetVisual> findVisualIds(Collection<Long> ids) {
        return ids.isEmpty() ? List.of() : visuals.selectByIds(ids);
    }

    public Optional<AssetVisual> findVisual(long id) { return Optional.ofNullable(visuals.selectById(id)); }
    public Optional<AssetVisual> lockVisual(long id) { return Optional.ofNullable(visuals.lock(id)); }
    public List<Long> busyVisualIds(long projectId, Collection<Long> ids) {
        return ids.isEmpty() ? List.of() : visuals.busyVisualIds(projectId, ids);
    }
    public void insertVisual(AssetVisual visual) { visuals.insert(visual); }
    public void updateVisual(AssetVisual visual) { visuals.updateById(visual); }

    /** 删除指定图片项记录。 */
    public void deleteVisual(long visualId) { visuals.deleteById(visualId); }

    /** 清空资产的基准图指针（仅当当前基准图匹配目标图片项时生效），避免 MyBatis-Plus 默认忽略 null 字段。 */
    public int clearPrimaryVisual(long assetId, long primaryVisualId, String actor) {
        return assets.update(null, Wrappers.<ProjectAsset>lambdaUpdate()
                .eq(ProjectAsset::getId, assetId)
                .eq(ProjectAsset::getPrimaryVisualId, primaryVisualId)
                .set(ProjectAsset::getPrimaryVisualId, null)
                .set(ProjectAsset::getUpdatedBy, actor));
    }

    public void publishVisual(long visualId, long artifactId, String actor) {
        visuals.update(null, Wrappers.<AssetVisual>lambdaUpdate().eq(AssetVisual::getId, visualId)
                .set(AssetVisual::getCurrentArtifactId, artifactId).set(AssetVisual::getUpdatedBy, actor));
    }

    /** 在调用方事务中锁定图片项并条件回填正向译文。 */
    public int backfillVisualPromptZh(long visualId, String expectedPrompt, String promptZh) {
        return backfillVisualTranslation(visualId, expectedPrompt, promptZh, AssetVisual::getPrompt, AssetVisual::getPromptZh);
    }

    /** 在调用方事务中锁定图片项并条件回填负向译文。 */
    public int backfillVisualNegativePromptZh(long visualId, String expectedNegativePrompt, String negativePromptZh) {
        return backfillVisualTranslation(visualId, expectedNegativePrompt, negativePromptZh,
                AssetVisual::getNegativePrompt, AssetVisual::getNegativePromptZh);
    }

    /** 锁内逐字符比较去除首尾空白后的原稿，保留并发保存的译文及后台写入审计。 */
    private int backfillVisualTranslation(long visualId, String expectedEnglish, String translatedChinese,
            SFunction<AssetVisual, String> source, SFunction<AssetVisual, String> translation) {
        AssetVisual visual = visuals.lock(visualId);
        if (visual == null || StringUtils.hasText(translation.apply(visual))) {
            return 0;
        }
        String english = source.apply(visual);
        if (english == null || !Objects.equals(english.strip(), expectedEnglish)) {
            return 0;
        }
        return visuals.update(null, Wrappers.<AssetVisual>lambdaUpdate()
                .eq(AssetVisual::getId, visualId)
                .set(translation, translatedChinese)
                .set(AssetVisual::getUpdatedBy, SystemActor.STEP_EXECUTION.code()));
    }

    /** 批量按所属图片项主键有序读取参考关系与角色标记。 */
    public List<AssetVisualReference> findReferences(Collection<Long> visualIds) {
        return visualIds == null || visualIds.isEmpty() ? List.of() : references.findByVisualIds(visualIds);
    }

    /** 查询所有将指定图片项作为参考图的图片项主键，用于删除前联动检查未结束生图任务。 */
    public List<Long> findReferencingVisualIds(long referenceVisualId) {
        return references.findReferencingVisualIds(referenceVisualId);
    }

    /** 调用者持有图片项行锁，成组替换参考图选择、作用角色及顺序。 */
    public void replaceReferences(long visualId, List<AssetVisualReference> choices) {
        references.deleteByVisualId(visualId);
        if (choices != null && !choices.isEmpty()) {
            references.insertBatch(choices);
        }
    }

    /** 删除图片项自身引用及被其他图片项引用的全部参考关系。 */
    public void deleteReferencesInvolving(long visualId) {
        references.deleteInvolvingVisualId(visualId);
    }

    public List<CreativeArtifact> findArtifacts(Collection<Long> ids) {
        return ids.isEmpty() ? List.of() : artifacts.selectByIds(ids);
    }
}
