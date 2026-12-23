package com.manga.repository;

import com.manga.common.enums.LipSyncStatus;
import com.manga.common.enums.ShotDriveMode;
import com.manga.common.enums.ShotFrameRole;
import com.manga.common.enums.ShotMediaReviewStatus;
import com.manga.common.enums.TtsSynthesisStatus;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.GenerationJob;
import com.manga.entity.StoryboardDialogue;
import com.manga.entity.StoryboardScene;
import com.manga.entity.StoryboardShot;
import com.manga.entity.StoryboardShotFrame;
import com.manga.entity.StoryboardShotTake;
import com.manga.mapper.CreativeArtifactMapper;
import com.manga.mapper.GenerationJobMapper;
import com.manga.mapper.StoryboardDialogueMapper;
import com.manga.mapper.StoryboardSceneMapper;
import com.manga.mapper.StoryboardShotFrameMapper;
import com.manga.mapper.StoryboardShotMapper;
import com.manga.mapper.StoryboardShotTakeMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 导演场次、跨镜对白、关键帧版本与候选视频的统一持久化仓储。
 * 所有查询均采用单表索引扫描与批量 {@code IN} 装配，避免多表联查。
 */
@Repository
@RequiredArgsConstructor
public class StoryboardDirectingRepository {

    private final StoryboardSceneMapper sceneMapper;
    private final StoryboardDialogueMapper dialogueMapper;
    private final StoryboardShotMapper shotMapper;
    private final StoryboardShotFrameMapper frameMapper;
    private final StoryboardShotTakeMapper takeMapper;
    private final GenerationJobMapper jobMapper;
    private final CreativeArtifactMapper artifactMapper;

    /** 查询项目（及可选章节）下的全部导演场次。 */
    public List<StoryboardScene> findScenes(long projectId, Long chapterId) {
        return sceneMapper.findByProject(projectId, chapterId);
    }

    /** 查询单个导演场次。 */
    public Optional<StoryboardScene> findScene(long projectId, long sceneId) {
        return Optional.ofNullable(sceneMapper.findByProjectAndId(projectId, sceneId));
    }

    /** 计算项目/章节下新导演场次的排序号。 */
    public int nextSceneSortOrder(long projectId, Long chapterId) {
        return sceneMapper.findNextSortOrder(projectId, chapterId);
    }

    /** 插入导演场次并返回填充主键后的实体。 */
    public StoryboardScene insertScene(StoryboardScene scene) {
        sceneMapper.insert(scene);
        return scene;
    }

    /** 更新项目内导演场次。 */
    public boolean updateScene(StoryboardScene scene, long projectId) {
        return sceneMapper.updateInProject(scene, projectId) > 0;
    }

    /** 删除导演场次前先解除旗下镜头的场次引用。 */
    public boolean deleteScene(long projectId, long sceneId, String actor) {
        shotMapper.clearSceneReference(projectId, sceneId, actor);
        return sceneMapper.deleteInProject(projectId, sceneId) > 0;
    }

    /** 查询单个场次下的独立对白列表。 */
    public List<StoryboardDialogue> findDialogues(long projectId, long sceneId) {
        return dialogueMapper.findBySceneId(projectId, sceneId);
    }

    /** 批量查询多个场次的独立对白列表。 */
    public List<StoryboardDialogue> findDialoguesByScenes(long projectId, List<Long> sceneIds) {
        if (sceneIds == null || sceneIds.isEmpty()) {
            return List.of();
        }
        return dialogueMapper.findBySceneIds(projectId, sceneIds);
    }

    /** 插入单条场次对白。 */
    public StoryboardDialogue insertDialogue(StoryboardDialogue dialogue) {
        dialogueMapper.insert(dialogue);
        return dialogue;
    }

    /** 更新单条场次对白。 */
    public void updateDialogue(StoryboardDialogue dialogue, long projectId) {
        dialogueMapper.updateInProject(dialogue, projectId);
    }

    /** 查询单条场次对白。 */
    public Optional<StoryboardDialogue> findDialogue(long projectId, long dialogueId) {
        return Optional.ofNullable(dialogueMapper.findByProjectAndId(projectId, dialogueId));
    }

    /** 回写单条对白的 TTS 干声结果与实测时长。 */
    public boolean updateDialogueTts(long projectId, long dialogueId, Long audioArtifactId, String audioUrl,
            Integer actualDurationMs, Integer endOffsetMs, TtsSynthesisStatus status, String actor) {
        return dialogueMapper.updateTtsResult(projectId, dialogueId, audioArtifactId, audioUrl,
                actualDurationMs, endOffsetMs, status, actor) > 0;
    }

    /** 删除场次下不在保留列表中的对白。 */
    public void deleteMissingDialogues(long projectId, long sceneId, List<Long> keepIds) {
        dialogueMapper.deleteMissingInScene(projectId, sceneId, keepIds);
    }

    /** 按导演场次集合批量查询镜头列表。 */
    public List<StoryboardShot> findShotsByScenes(long projectId, List<Long> sceneIds) {
        if (sceneIds == null || sceneIds.isEmpty()) {
            return List.of();
        }
        return shotMapper.findByProjectAndSceneIds(projectId, sceneIds);
    }

    /** 查询项目与可选章节下全部镜头（含未归入场次的镜头）。 */
    public List<StoryboardShot> findAllShots(long projectId, Long chapterId) {
        return shotMapper.findAllByProjectId(projectId, chapterId);
    }

    /** 按项目与镜头主键精确查询镜头。 */
    public Optional<StoryboardShot> findShot(long projectId, long shotId) {
        return Optional.ofNullable(shotMapper.findByProjectAndId(projectId, shotId));
    }

    /** 更新单镜 V2 导演字段与语义版本。 */
    public boolean updateShotDirecting(StoryboardShot shot, long projectId) {
        return shotMapper.updateDirectingInProject(shot, projectId) > 0;
    }

    /** 更新镜头当前采用的首帧指针并同步预览图。 */
    public void adoptFirstFrame(long projectId, long shotId, Long frameId, Long artifactId, String imageUrl, String actor) {
        shotMapper.adoptFirstFrame(projectId, shotId, frameId, artifactId, imageUrl, actor);
    }

    /** 更新镜头当前采用的尾帧指针。 */
    public void adoptLastFrame(long projectId, long shotId, Long frameId, String actor) {
        shotMapper.adoptLastFrame(projectId, shotId, frameId, actor);
    }

    /** 更新镜头当前采用的候选视频指针。 */
    public void adoptTake(long projectId, long shotId, Long takeId, String actor) {
        shotMapper.adoptTake(projectId, shotId, takeId, actor);
    }

    /** 批量查询镜头关键帧列表。 */
    public List<StoryboardShotFrame> findFramesByShots(long projectId, List<Long> shotIds) {
        if (shotIds == null || shotIds.isEmpty()) {
            return List.of();
        }
        return frameMapper.findByShotIds(projectId, shotIds);
    }

    /** 查询项目内带依赖引用的未过期关键帧（供精准标脏）。 */
    public List<StoryboardShotFrame> findActiveFrameDependencies(long projectId, List<Long> shotIds) {
        return frameMapper.findActiveDependencies(projectId, shotIds);
    }

    /** 查询单个关键帧。 */
    public Optional<StoryboardShotFrame> findFrame(long projectId, long frameId) {
        return Optional.ofNullable(frameMapper.findByProjectAndId(projectId, frameId));
    }

    /** 分配同镜头同帧角色的下一个版本号。 */
    public int nextFrameVersion(long shotId, ShotFrameRole role) {
        return frameMapper.findNextVersionNo(shotId, role);
    }

    /** 插入关键帧版本记录。 */
    public StoryboardShotFrame insertFrame(StoryboardShotFrame frame) {
        frameMapper.insert(frame);
        return frame;
    }

    /** 更新关键帧审核结论。 */
    public boolean updateFrameReview(long projectId, long frameId, ShotMediaReviewStatus status,
            String reviewNote, boolean clearStale, String actor) {
        return frameMapper.updateReview(projectId, frameId, status, reviewNote, clearStale, actor) > 0;
    }

    /** 批量标记受影响关键帧为待复核。 */
    public int markFramesStale(long projectId, List<Long> frameIds, String staleReason, String actor) {
        if (frameIds == null || frameIds.isEmpty()) {
            return 0;
        }
        return frameMapper.markStaleByIds(projectId, frameIds, staleReason, actor);
    }

    /** 批量清除人工确认保留旧版的关键帧待复核标志。 */
    public int clearFramesStale(long projectId, List<Long> frameIds, String actor) {
        if (frameIds == null || frameIds.isEmpty()) {
            return 0;
        }
        return frameMapper.clearStaleByIds(projectId, frameIds, actor);
    }

    /** 在媒体作业转存完成时，按 BIGINT 作业主键同步回填关键帧与候选视频的产物指针。 */
    public void bindMaterializedArtifact(long generationJobPkId, long artifactId, String mediaUrl, String actor) {
        frameMapper.bindArtifactByJobId(generationJobPkId, artifactId, mediaUrl, actor);
        takeMapper.bindArtifactByJobId(generationJobPkId, artifactId, mediaUrl, actor);
    }

    /** 批量查询镜头候选视频列表。 */
    public List<StoryboardShotTake> findTakesByShots(long projectId, List<Long> shotIds) {
        if (shotIds == null || shotIds.isEmpty()) {
            return List.of();
        }
        return takeMapper.findByShotIds(projectId, shotIds);
    }

    /** 查询项目内带依赖引用的未过期候选视频（供精准标脏）。 */
    public List<StoryboardShotTake> findActiveTakeDependencies(long projectId, List<Long> shotIds) {
        return takeMapper.findActiveDependencies(projectId, shotIds);
    }

    /** 查询单个候选视频。 */
    public Optional<StoryboardShotTake> findTake(long projectId, long takeId) {
        return Optional.ofNullable(takeMapper.findByProjectAndId(projectId, takeId));
    }

    /** 分配同镜头下一个候选视频序号。 */
    public int nextTakeNo(long shotId) {
        return takeMapper.findNextTakeNo(shotId);
    }

    /** 插入候选视频记录。 */
    public StoryboardShotTake insertTake(StoryboardShotTake take) {
        takeMapper.insert(take);
        return take;
    }

    /** 更新候选视频裁切区间、审核结果与复盘记录。 */
    public boolean updateTakeReviewAndTrim(long projectId, long takeId, int trimStartMs, Integer trimEndMs,
            String experimentGroup, ShotMediaReviewStatus status, String evaluationJson,
            boolean clearStale, String actor) {
        return takeMapper.updateTakeReviewAndTrim(projectId, takeId, trimStartMs, trimEndMs,
                experimentGroup, status, evaluationJson, clearStale, actor) > 0;
    }

    /** 批量标记受影响候选视频为待复核。 */
    public int markTakesStale(long projectId, List<Long> takeIds, String staleReason, String actor) {
        if (takeIds == null || takeIds.isEmpty()) {
            return 0;
        }
        return takeMapper.markStaleByIds(projectId, takeIds, staleReason, actor);
    }

    /** 批量清除人工确认保留旧版的候选视频待复核标志。 */
    public int clearTakesStale(long projectId, List<Long> takeIds, String actor) {
        if (takeIds == null || takeIds.isEmpty()) {
            return 0;
        }
        return takeMapper.clearStaleByIds(projectId, takeIds, actor);
    }

    /** 更新候选视频按需口型同步状态及结果地址。 */
    public boolean updateTakeLipSync(long projectId, long takeId, Long artifactId, String mediaUrl,
            LipSyncStatus status, String actor) {
        return takeMapper.updateLipSync(projectId, takeId, artifactId, mediaUrl, status, actor) > 0;
    }

    /** 挂载候选视频 P5 动作/运镜参考视频与 3D 白模元数据。 */
    public boolean updateTakeMotionRef(long projectId, long takeId, ShotDriveMode driveMode,
            String motionRefUrl, String motionRefMetaJson, String actor) {
        return takeMapper.updateMotionRef(projectId, takeId, driveMode, motionRefUrl, motionRefMetaJson, actor) > 0;
    }

    /** 按数据库 BIGINT 主键批量读取生成作业状态摘要，避免 JOIN 与大字段加载。 */
    public Map<Long, GenerationJob> findJobSummariesByIds(List<Long> jobPkIds) {
        if (jobPkIds == null || jobPkIds.isEmpty()) {
            return Map.of();
        }
        List<Long> distinct = jobPkIds.stream().distinct().toList();
        return jobMapper.findSummariesByIds(distinct).stream()
                .collect(Collectors.toMap(GenerationJob::getId, Function.identity(), (left, right) -> left));
    }

    /** 按项目与业务 jobId 定位生成作业（用于拿到 BIGINT 主键与快照）。 */
    public Optional<GenerationJob> findJobByBusinessId(long projectId, String jobKey) {
        if (jobKey == null || jobKey.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(jobMapper.findByProjectAndJobId(projectId, jobKey.strip()));
    }

    /** 按产物主键批量读取产物元数据（无联查）。 */
    public Map<Long, CreativeArtifact> findArtifactsByIds(List<Long> artifactIds) {
        if (artifactIds == null || artifactIds.isEmpty()) {
            return Map.of();
        }
        List<Long> distinct = artifactIds.stream().distinct().toList();
        return artifactMapper.findByIds(distinct).stream()
                .collect(Collectors.toMap(CreativeArtifact::getId, Function.identity(), (left, right) -> left));
    }
}
