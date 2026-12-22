package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.enums.ShotFrameRole;
import com.manga.dto.directing.StoryboardDirectingModels.ShotDependencyRefs;
import com.manga.entity.StoryboardShotFrame;
import com.manga.entity.StoryboardShotTake;
import com.manga.repository.StoryboardDirectingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 非破坏性上游依赖标脏服务：
 * 当场次、分镜、跨镜对白、关键帧或资产视觉设定发生实质变更时，仅将真正引用了对应上游对象的关键帧与候选视频标记为
 * {@code stale = true} 并写明原因，保留历史产物和已采用指针可继续预览/播放，杜绝无关字段修改引发误伤返工。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class StoryboardLineageService {

    private final StoryboardDirectingRepository repository;
    private final StoryboardSemanticFingerprint fingerprint;
    private final ChangeSetCodec codec;

    /**
     * 当场次导演卡或连续性圣经发生实质语义变更时，仅标脏引用该场次的下游关键帧与候选视频。
     *
     * @param projectId 项目主键
     * @param sceneId 导演场次主键
     * @param newSceneVersion 递增后的场次语义版本
     * @param reason 待复核说明
     * @param actor 操作者标识
     */
    public void markStaleOnSceneChanged(long projectId, long sceneId, int newSceneVersion, String reason, String actor) {
        markAffected(projectId, null,
                refs -> fingerprint.referencesOutdatedScene(refs, sceneId, newSceneVersion),
                reason, actor);
    }

    /**
     * 当单个分镜发生实质视觉语义变更时，仅标脏该镜头下版本落后的关键帧与候选视频。
     *
     * @param projectId 项目主键
     * @param shotId 镜头主键
     * @param newShotVersion 递增后的镜头语义版本
     * @param reason 待复核说明
     * @param actor 操作者标识
     */
    public void markStaleOnShotChanged(long projectId, long shotId, int newShotVersion, String reason, String actor) {
        markAffected(projectId, List.of(shotId),
                refs -> fingerprint.referencesOutdatedShot(refs, newShotVersion),
                reason, actor);
    }

    /**
     * 当场次内某些对白发生实质文本/语气/时间落点变更或删除时，仅标脏实际引用了这些对白的下游视频。
     *
     * @param projectId 项目主键
     * @param sceneShotIds 该场次下的镜头主键列表
     * @param changedDialogueVersions 变更对白主键到最新版本的映射（删除项传 {@link Integer#MAX_VALUE}）
     * @param reason 待复核说明
     * @param actor 操作者标识
     */
    public void markStaleOnDialogueChanged(
            long projectId,
            List<Long> sceneShotIds,
            Map<Long, Integer> changedDialogueVersions,
            String reason,
            String actor) {
        if (sceneShotIds == null || sceneShotIds.isEmpty()
                || changedDialogueVersions == null || changedDialogueVersions.isEmpty()) {
            return;
        }
        markAffected(projectId, sceneShotIds,
                refs -> fingerprint.referencesOutdatedDialogue(refs, changedDialogueVersions),
                reason, actor);
    }

    /**
     * 当镜头切换采纳的首帧或尾帧时，仅将依赖旧帧的尾帧和候选视频标为待复核，不删除或覆盖旧视频。
     *
     * @param projectId 项目主键
     * @param shotId 镜头主键
     * @param role 变更的帧用途（FIRST / LAST）
     * @param previousAdoptedFrameId 原采纳帧主键（可为空）
     * @param newAdoptedFrameId 新采纳帧主键
     * @param reason 待复核说明
     * @param actor 操作者标识
     */
    public void markStaleOnFrameAdopted(
            long projectId,
            long shotId,
            ShotFrameRole role,
            Long previousAdoptedFrameId,
            long newAdoptedFrameId,
            String reason,
            String actor) {
        boolean firstFrame = role == ShotFrameRole.FIRST;
        markAffected(projectId, List.of(shotId),
                refs -> fingerprint.referencesOutdatedFrame(refs, previousAdoptedFrameId, newAdoptedFrameId, firstFrame),
                reason, actor);
        // 若上一镜末帧（或被接续的首帧）切换了采纳版本，则级联标脏跨镜继承该帧的下游镜头首帧（不删除旧帧）。
        markAffected(projectId, null,
                refs -> fingerprint.referencesInheritedFrame(refs, shotId, previousAdoptedFrameId, newAdoptedFrameId),
                "上游镜头已切换采纳关键帧，跨镜接续该帧的下游首帧待复核", actor);
    }

    /**
     * 批量确认并清除人工决定继续保留的历史关键帧或候选视频待复核标记。
     *
     * @param projectId 项目主键
     * @param frameIds 需要清除待复核的关键帧主键列表
     * @param takeIds 需要清除待复核的候选视频主键列表
     * @param actor 操作者标识
     * @return 实际清除的关键帧与候选视频数量总和
     */
    public int acknowledgeStaleItems(long projectId, List<Long> frameIds, List<Long> takeIds, String actor) {
        int clearedFrames = repository.clearFramesStale(projectId, frameIds, actor);
        int clearedTakes = repository.clearTakesStale(projectId, takeIds, actor);
        if (clearedFrames > 0 || clearedTakes > 0) {
            log.info("Storyboard stale acknowledged projectId={} clearedFrames={} clearedTakes={}",
                    projectId, clearedFrames, clearedTakes);
        }
        return clearedFrames + clearedTakes;
    }

    /**
     * 当某张资产设定图发布新产物时，仅标脏实际引用该视觉项的关键帧与候选视频。
     *
     * @param projectId 项目主键
     * @param visualId 资产视觉项主键
     * @param newArtifactId 新发布产物主键
     * @param reason 待复核说明
     * @param actor 操作者标识
     */
    public void markStaleOnAssetVisualPublished(
            long projectId, long visualId, long newArtifactId, String reason, String actor) {
        markAffected(projectId, null,
                refs -> fingerprint.referencesOutdatedVisual(refs, visualId, newArtifactId),
                reason, actor);
    }

    /**
     * 当资产的外貌、服饰、环境、光照或材质发生实质变更时，仅标脏引用该资产的关键帧与候选视频。
     *
     * @param projectId 项目主键
     * @param assetId 项目资产主键
     * @param reason 待复核说明
     * @param actor 操作者标识
     */
    public void markStaleOnAssetProfileChanged(long projectId, long assetId, String reason, String actor) {
        markAffected(projectId, null,
                refs -> fingerprint.referencesAsset(refs, assetId),
                reason, actor);
    }

    /** 统一扫描限定范围内的未过期依赖快照并批量标脏受影响帧与视频。 */
    private void markAffected(
            long projectId,
            List<Long> shotIds,
            Predicate<ShotDependencyRefs> matcher,
            String reason,
            String actor) {
        List<Long> affectedFrameIds = new ArrayList<>();
        for (StoryboardShotFrame frame : repository.findActiveFrameDependencies(projectId, shotIds)) {
            ShotDependencyRefs refs = parseRefs(frame.getDependencyRefsJson());
            if (matcher.test(refs)) {
                affectedFrameIds.add(frame.getId());
            }
        }
        List<Long> affectedTakeIds = new ArrayList<>();
        for (StoryboardShotTake take : repository.findActiveTakeDependencies(projectId, shotIds)) {
            ShotDependencyRefs refs = parseRefs(take.getDependencyRefsJson());
            if (matcher.test(refs)) {
                affectedTakeIds.add(take.getId());
            }
        }
        int markedFrames = repository.markFramesStale(projectId, affectedFrameIds, reason, actor);
        int markedTakes = repository.markTakesStale(projectId, affectedTakeIds, reason, actor);
        if (markedFrames > 0 || markedTakes > 0) {
            log.info("Storyboard downstream marked stale projectId={} markedFrames={} markedTakes={} reason={}",
                    projectId, markedFrames, markedTakes, reason);
        }
    }

    /** 安全解析冻结的依赖引用快照，忽略异常或历史空值。 */
    private ShotDependencyRefs parseRefs(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return codec.read(json, ShotDependencyRefs.class);
        } catch (RuntimeException exception) {
            log.debug("Skip unreadable dependency snapshot exceptionType={}", exception.getClass().getSimpleName());
            return null;
        }
    }
}
