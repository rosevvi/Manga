package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.dto.directing.StoryboardDirectingModels.CharacterShotState;
import com.manga.dto.directing.StoryboardDirectingModels.SceneDirectingNotes;
import com.manga.dto.directing.StoryboardDirectingModels.ShotContinuityState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotDependencyRefs;
import com.manga.entity.ProjectAsset;
import com.manga.entity.StoryboardDialogue;
import com.manga.entity.StoryboardScene;
import com.manga.entity.StoryboardShot;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 计算场次、分镜、对白与资产的实质视觉语义指纹，并精准判定某条下游记录是否真正受上游变更影响。
 * 刻意排除标题、展示名称、排序等非画面字段，确保修改无关展示信息时绝不误触下游返工。
 */
@Component
@RequiredArgsConstructor
public class StoryboardSemanticFingerprint {

    private final ChangeSetCodec codec;

    /**
     * 计算导演场次的实质视觉语义 SHA-256 指纹（排除展示标题、编号与排序）。
     *
     * @param scene 导演场次实体
     * @param notes 场次导演卡扩展结构
     * @return 64 位小写十六进制哈希
     */
    public String sceneHash(StoryboardScene scene, SceneDirectingNotes notes) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sceneAssetId", scene.getSceneAssetId());
        payload.put("realityMode", scene.getRealityMode() == null ? null : scene.getRealityMode().name());
        payload.put("coreConflict", norm(scene.getCoreConflict()));
        payload.put("perspective", norm(scene.getPerspective()));
        payload.put("emotionalArc", norm(scene.getEmotionalArc()));
        payload.put("lightingDirection", norm(scene.getLightingDirection()));
        payload.put("spatialAxis", norm(scene.getSpatialAxis()));
        if (notes != null) {
            payload.put("allowedAdaptation", norm(notes.allowedAdaptation()));
            payload.put("audienceFocusPoints", normList(notes.audienceFocusPoints()));
            payload.put("explicitExclusions", normList(notes.explicitExclusions()));
            payload.put("characterInitialStates", normalizeCharacterStates(notes.characterInitialStates()));
        }
        return sha256(codec.write(payload));
    }

    /**
     * 计算单镜 V2 实质视觉语义 SHA-256 指纹（排除展示标题、镜号、排序与纯管理状态）。
     *
     * @param shot 分镜实体
     * @param state 跨镜人物状态与触发契约
     * @return 64 位小写十六进制哈希
     */
    public String shotHash(StoryboardShot shot, ShotContinuityState state) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sceneId", shot.getSceneId());
        payload.put("purpose", norm(shot.getPurpose()));
        payload.put("realityMode", shot.getRealityMode() == null ? null : shot.getRealityMode().name());
        payload.put("shotType", norm(shot.getShotType()));
        payload.put("cameraMovement", norm(shot.getCameraMovement()));
        payload.put("driveMode", shot.getDriveMode() == null ? null : shot.getDriveMode().name());
        payload.put("motionDifficulty", shot.getMotionDifficulty() == null ? null : shot.getMotionDifficulty().name());
        payload.put("content", norm(shot.getContent()));
        payload.put("startState", norm(shot.getStartState()));
        payload.put("coreChange", norm(shot.getCoreChange()));
        payload.put("endState", norm(shot.getEndState()));
        payload.put("soundEffect", norm(shot.getSoundEffect()));
        if (state != null) {
            payload.put("characterStates", normalizeCharacterStates(state.characterStates()));
            payload.put("trigger", state.trigger());
            payload.put("mustShow", normList(state.mustShow()));
            payload.put("depthOfField", norm(state.depthOfField()));
            payload.put("constraints", normList(state.constraints()));
            payload.put("requiredEvents", state.requiredEvents());
            payload.put("carryOverFromPrev", norm(state.carryOverFromPrev()));
        }
        return sha256(codec.write(payload));
    }

    /**
     * 判断单条对白的实质语义是否发生变化（仅比较说话人、类型、台词原文、语气与时间落点；展示名改写不触发）。
     *
     * @param previous 变更前对白
     * @param next 变更后对白
     * @return 若发生实质变化返回 true
     */
    public boolean dialogueSemanticallyChanged(StoryboardDialogue previous, StoryboardDialogue next) {
        if (previous == null || next == null) {
            return true;
        }
        return !Objects.equals(previous.getSpeakerAssetId(), next.getSpeakerAssetId())
                || !Objects.equals(norm(previous.getDialogueType()), norm(next.getDialogueType()))
                || !Objects.equals(norm(previous.getSpokenText()), norm(next.getSpokenText()))
                || !Objects.equals(norm(previous.getDeliveryTone()), norm(next.getDeliveryTone()))
                || !Objects.equals(previous.getStartOffsetMs(), next.getStartOffsetMs())
                || !Objects.equals(previous.getEndOffsetMs(), next.getEndOffsetMs());
    }

    /**
     * 判断资产编辑是否改变了影响画面的视觉设定（忽略 displayName、roleLabel 与 overview 等纯展示文本）。
     *
     * @param before 更新前资产快照
     * @param after 更新后资产实体
     * @return 若视觉设定发生实质变更返回 true
     */
    public boolean assetVisualProfileChanged(ProjectAsset before, ProjectAsset after) {
        if (before == null || after == null) {
            return false;
        }
        return !Objects.equals(norm(before.getAppearanceDescription()), norm(after.getAppearanceDescription()))
                || !Objects.equals(norm(before.getCostumeDescription()), norm(after.getCostumeDescription()))
                || !Objects.equals(norm(before.getEnvironmentDescription()), norm(after.getEnvironmentDescription()))
                || !Objects.equals(norm(before.getLightingDescription()), norm(after.getLightingDescription()))
                || !Objects.equals(norm(before.getMaterialDescription()), norm(after.getMaterialDescription()))
                || !Objects.equals(before.getPrimaryVisualId(), after.getPrimaryVisualId());
    }

    /**
     * 检查目标依赖引用是否实际引用了指定场次且版本已落后。
     *
     * @param refs 下游冻结的依赖引用
     * @param sceneId 变更的场次主键
     * @param newSceneVersion 变更后的场次语义版本
     * @return 是否受影响
     */
    public boolean referencesOutdatedScene(ShotDependencyRefs refs, long sceneId, int newSceneVersion) {
        if (refs == null || !Objects.equals(refs.sceneId(), sceneId)) {
            return false;
        }
        return refs.sceneContentVersion() == null || refs.sceneContentVersion() < newSceneVersion;
    }

    /**
     * 检查目标依赖引用是否依赖了过期的镜头语义版本。
     *
     * @param refs 下游冻结的依赖引用
     * @param newShotVersion 变更后的镜头语义版本
     * @return 是否受影响
     */
    public boolean referencesOutdatedShot(ShotDependencyRefs refs, int newShotVersion) {
        if (refs == null) {
            return false;
        }
        return refs.shotContentVersion() == null || refs.shotContentVersion() < newShotVersion;
    }

    /**
     * 检查目标依赖引用是否实际引用了指定首帧/尾帧（不含变更帧自身）。
     *
     * @param refs 下游冻结的依赖引用
     * @param replacedFrameId 原依赖帧主键（可为空，表示该镜头切换了采纳首帧）
     * @param newAdoptedFrameId 新采纳的帧主键
     * @param firstFrame true 表示首帧变更，false 表示尾帧变更
     * @return 是否受影响
     */
    public boolean referencesOutdatedFrame(ShotDependencyRefs refs, Long replacedFrameId, long newAdoptedFrameId, boolean firstFrame) {
        if (refs == null) {
            return false;
        }
        Long usedFrameId = firstFrame ? refs.firstFrameId() : refs.lastFrameId();
        if (usedFrameId == null) {
            return false;
        }
        if (Objects.equals(usedFrameId, newAdoptedFrameId)) {
            return false;
        }
        return replacedFrameId == null || Objects.equals(usedFrameId, replacedFrameId);
    }

    /**
     * 检查目标依赖引用是否通过跨镜末帧接续继承了已被替换的上游镜头帧。
     *
     * @param refs 下游冻结的依赖引用
     * @param sourceShotId 变更帧所属的上游镜头主键
     * @param replacedFrameId 原被采纳的来源帧主键（可为空）
     * @param newAdoptedFrameId 新采纳的来源帧主键
     * @return 是否受跨镜级联变更影响
     */
    public boolean referencesInheritedFrame(
            ShotDependencyRefs refs,
            long sourceShotId,
            Long replacedFrameId,
            long newAdoptedFrameId) {
        if (refs == null || refs.inheritedFromFrameId() == null) {
            return false;
        }
        if (refs.inheritedFromShotId() != null && !Objects.equals(refs.inheritedFromShotId(), sourceShotId)) {
            return false;
        }
        if (Objects.equals(refs.inheritedFromFrameId(), newAdoptedFrameId)) {
            return false;
        }
        return replacedFrameId == null || Objects.equals(refs.inheritedFromFrameId(), replacedFrameId);
    }

    /**
     * 检查目标依赖引用是否实际引用了某张已替换产物的资产设定图。
     *
     * @param refs 下游冻结的依赖引用
     * @param visualId 发生新产物发布的资产视觉项主键
     * @param newArtifactId 新发布的产物主键
     * @return 是否受影响
     */
    public boolean referencesOutdatedVisual(ShotDependencyRefs refs, long visualId, long newArtifactId) {
        if (refs == null || refs.assetVisualArtifacts() == null || !refs.assetVisualArtifacts().containsKey(visualId)) {
            return false;
        }
        return !Objects.equals(refs.assetVisualArtifacts().get(visualId), newArtifactId);
    }

    /**
     * 检查目标依赖引用是否实际引用了某个发生视觉设定变更的资产。
     *
     * @param refs 下游冻结的依赖引用
     * @param assetId 发生视觉描述实质变更的资产主键
     * @return 是否受影响
     */
    public boolean referencesAsset(ShotDependencyRefs refs, long assetId) {
        return refs != null && refs.assetIds() != null && refs.assetIds().contains(assetId);
    }

    /**
     * 检查目标依赖引用是否实际引用了指定已变更的场次对白。
     *
     * @param refs 下游冻结的依赖引用
     * @param changedDialogues 发生实质变更或删除的对白版本映射（deleted 传 Integer.MAX_VALUE）
     * @return 是否受影响
     */
    public boolean referencesOutdatedDialogue(ShotDependencyRefs refs, Map<Long, Integer> changedDialogues) {
        if (refs == null || refs.dialogueVersions() == null || refs.dialogueVersions().isEmpty()
                || changedDialogues == null || changedDialogues.isEmpty()) {
            return false;
        }
        for (Map.Entry<Long, Integer> used : refs.dialogueVersions().entrySet()) {
            Integer latest = changedDialogues.get(used.getKey());
            if (latest != null && (used.getValue() == null || used.getValue() < latest)) {
                return true;
            }
        }
        return false;
    }

    /** 剥离角色展示名，只保留决定画面的物理姿态、位置、持物手、道具与造型版本。 */
    private List<Map<String, Object>> normalizeCharacterStates(List<CharacterShotState> states) {
        if (states == null || states.isEmpty()) {
            return List.of();
        }
        return states.stream().map(state -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("assetId", state.assetId());
            item.put("visualId", state.visualId());
            item.put("posture", norm(state.posture()));
            item.put("facing", norm(state.facing()));
            item.put("relativePosition", norm(state.relativePosition()));
            item.put("relativeHeight", norm(state.relativeHeight()));
            item.put("holdingHand", norm(state.holdingHand()));
            item.put("propAssetId", state.propAssetId());
            item.put("propState", norm(state.propState()));
            item.put("expression", norm(state.expression()));
            return item;
        }).toList();
    }

    private static List<String> normList(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream().map(StoryboardSemanticFingerprint::norm).filter(StringUtils::hasText).toList();
    }

    private static String norm(String value) {
        return StringUtils.hasText(value) ? value.strip() : "";
    }

    private static String sha256(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }
}
