package com.manga.agent.prompt;

import com.manga.agent.generation.ImageGenerationOption;
import com.manga.agent.generation.VideoGenerationConfigService;
import com.manga.agent.generation.VideoGenerationMode;
import com.manga.agent.generation.VideoOutputOptions;
import com.manga.common.enums.NarrativeRealityMode;
import com.manga.common.enums.ShotDriveMode;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotPromptCompileRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotPromptCompileResponse;
import com.manga.dto.directing.StoryboardDirectingModels.CharacterShotState;
import com.manga.dto.directing.StoryboardDirectingModels.SceneDirectingNotes;
import com.manga.dto.directing.StoryboardDirectingModels.ShotContinuityState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotTrigger;
import com.manga.dto.directing.StoryboardDirectingModels.ShotValidationIssue;
import com.manga.entity.MangaProject;
import com.manga.entity.StoryboardDialogue;
import com.manga.entity.StoryboardScene;
import com.manga.entity.StoryboardShot;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 分模式关键帧与视频动作提示词编译器：
 * <ul>
 *   <li>{@code FIRST_FRAME} / {@code LAST_FRAME}：仅编译单一静态瞬间，首帧保留动作余量，尾帧以首帧为基准，消除过程词与状态冲突；</li>
 *   <li>{@code I2V} / {@code FLF2V}：画风、外貌、布景已由首尾帧像素锁定，编译为精炼高信号动作稿，不再重复拼接长篇画风/设定单；</li>
 *   <li>{@code MOTION_REF}：聚焦动作微调、表情与物理反馈，不写与参考视频冲突的运镜；</li>
 *   <li>{@code MULTI_REF} / {@code TEXT}：紧凑绑定主体站位、核心动作与精炼画风，避免冗长静态描写稀释动作。</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class StoryboardVideoPromptCompiler {

    private final VideoGenerationConfigService videoConfigs;

    /**
     * 按目标类型（FIRST_FRAME / LAST_FRAME / VIDEO）和驱动模式编译草稿及最终提交正文，并同步检查供应商能力边界。
     *
     * @param project 项目实体（用于解析统一画风，仅在非首尾帧驱动时适度注入）
     * @param scene 导演场次（可为空）
     * @param sceneNotes 场次导演卡扩展（可为空）
     * @param shot 目标镜头
     * @param shotState 单镜跨镜人物状态与触发契约
     * @param dialogues 场次独立对白列表
     * @param userId 当前用户主键（用于核对自选模型配置能力）
     * @param request 编译请求参数
     * @param continuityIssues 预先计算好的连续性校验告警
     * @return 编译后的页面草稿、最终提交文本与模型能力提示
     */
    public ShotPromptCompileResponse compile(
            MangaProject project,
            StoryboardScene scene,
            SceneDirectingNotes sceneNotes,
            StoryboardShot shot,
            ShotContinuityState shotState,
            List<StoryboardDialogue> dialogues,
            long userId,
            ShotPromptCompileRequest request,
            List<ShotValidationIssue> continuityIssues) {
        String target = request.target().trim().toUpperCase(Locale.ROOT);
        ShotDriveMode driveMode = request.driveMode() != null
                ? request.driveMode()
                : Objects.requireNonNullElse(shot.getDriveMode(), ShotDriveMode.I2V);
        boolean chinese = !Boolean.FALSE.equals(request.chinese());
        boolean nativeAudio = Boolean.TRUE.equals(request.nativeAudio());

        String draft;
        String finalPrompt;
        boolean styleApplied = false;
        List<String> warnings = new ArrayList<>();

        if ("FIRST_FRAME".equals(target) || "LAST_FRAME".equals(target)) {
            boolean isFirst = "FIRST_FRAME".equals(target);
            draft = compileKeyframePrompt(scene, sceneNotes, shot, shotState, isFirst, chinese, request.extraInstruction());
            ProjectArtStyleResolver.ResolvedArtStyle style = ProjectArtStyleResolver.resolve(project);
            ProjectArtStyleResolver.StyledImagePrompt styled = ProjectArtStyleResolver.applyToImagePrompt(
                    draft, null, style, false, chinese);
            finalPrompt = styled.prompt();
            styleApplied = style != null && !Objects.equals(draft, finalPrompt);
            if (!isFirst && shot.getAdoptedFirstFrameId() == null) {
                warnings.add("尚未采纳首帧，建议先生成并审核通过首帧，再以首帧作为最高锚点生成尾帧");
            }
        } else {
            draft = compileVideoActionPrompt(scene, sceneNotes, shot, shotState, dialogues, driveMode, nativeAudio,
                    chinese, request.extraInstruction());
            VideoGenerationMode providerMode = toProviderMode(driveMode);
            if (providerMode == VideoGenerationMode.KEYFRAME) {
                // I2V / FLF2V 首尾帧像素已锁定画风与外貌，不再强行拼接画风和负向词以免冲淡动作信号。
                finalPrompt = VisualPromptFormatter.toVideoProviderPrompt(draft);
                styleApplied = false;
            } else {
                String normalized = VisualPromptFormatter.toVideoProviderPrompt(draft);
                ProjectArtStyleResolver.ResolvedArtStyle style = ProjectArtStyleResolver.resolve(project);
                finalPrompt = ProjectArtStyleResolver.applyToVideoPrompt(normalized, style);
                styleApplied = style != null && !Objects.equals(normalized, finalPrompt);
            }
            warnings.addAll(checkVideoModelCapabilities(shot, driveMode, request.seconds(), request.configId(),
                    nativeAudio, userId));
        }

        return new ShotPromptCompileResponse(
                target,
                driveMode,
                draft,
                finalPrompt,
                styleApplied,
                draft.length(),
                finalPrompt.length(),
                warnings,
                continuityIssues == null ? List.of() : continuityIssues);
    }

    /** 编译单静态时刻的关键帧（首帧起势 / 尾帧终态）提示词，剥离时间过程词与冲突状态。 */
    private String compileKeyframePrompt(
            StoryboardScene scene,
            SceneDirectingNotes sceneNotes,
            StoryboardShot shot,
            ShotContinuityState state,
            boolean firstFrame,
            boolean chinese,
            String extraInstruction) {
        List<String> clauses = new ArrayList<>();
        NarrativeRealityMode reality = resolveRealityMode(scene, shot);

        if (chinese) {
            if (!firstFrame) {
                clauses.add("承接已确认首帧的同一场景、光线、人物身份与轴线，仅推进至本镜结束瞬间");
            }
            if (StringUtils.hasText(shot.getShotType())) {
                clauses.add(shot.getShotType().strip() + "静态关键帧");
            }
            if (scene != null && StringUtils.hasText(scene.getPerspective())) {
                clauses.add(scene.getPerspective().strip());
            }
            if (scene != null && StringUtils.hasText(scene.getLightingDirection())) {
                clauses.add("时间与光照：" + scene.getLightingDirection().strip());
            }
            if (scene != null && StringUtils.hasText(scene.getSpatialAxis())) {
                clauses.add("空间关系：" + scene.getSpatialAxis().strip());
            }
            String moment = firstFrame ? shot.getStartState() : shot.getEndState();
            if (StringUtils.hasText(moment)) {
                clauses.add((firstFrame ? "起始静态瞬间：" : "结束静态瞬间：") + moment.strip());
            } else if (StringUtils.hasText(shot.getContent())) {
                clauses.add("画面内容：" + shot.getContent().strip());
            }
            String characters = formatCharactersZh(state.characterStates());
            if (StringUtils.hasText(characters)) {
                clauses.add("出场人物状态：" + characters);
            }
            if (state.mustShow() != null && !state.mustShow().isEmpty()) {
                clauses.add("画面必须完整可见：" + String.join("、", state.mustShow()));
            }
            if (StringUtils.hasText(state.depthOfField())) {
                clauses.add("景深：" + state.depthOfField().strip());
            }
            if (firstFrame && StringUtils.hasText(shot.getCoreChange())) {
                clauses.add("保留动作起势余量，尚未完成后续变化（" + shot.getCoreChange().strip() + "）");
            }
            List<String> exclusions = collectExclusions(sceneNotes, state, reality, true);
            if (!exclusions.isEmpty()) {
                clauses.add("排除：" + String.join("、", exclusions));
            }
            if (StringUtils.hasText(extraInstruction)) {
                clauses.add(extraInstruction.strip());
            }
            return String.join("。", clauses) + "。";
        }

        if (!firstFrame) {
            clauses.add("Continuity ending keyframe locked strictly to the approved starting frame's location, lighting, character identity, and camera axis");
        }
        if (StringUtils.hasText(shot.getShotType())) {
            clauses.add("Static cinematic keyframe, framing: " + shot.getShotType().strip());
        }
        if (scene != null && StringUtils.hasText(scene.getPerspective())) {
            clauses.add("Perspective: " + scene.getPerspective().strip());
        }
        if (scene != null && StringUtils.hasText(scene.getLightingDirection())) {
            clauses.add("Lighting: " + scene.getLightingDirection().strip());
        }
        String moment = firstFrame ? shot.getStartState() : shot.getEndState();
        if (StringUtils.hasText(moment)) {
            clauses.add((firstFrame ? "Opening static pose: " : "Ending static pose: ") + moment.strip());
        } else if (StringUtils.hasText(shot.getContent())) {
            clauses.add("Visual subject: " + shot.getContent().strip());
        }
        String characters = formatCharactersZh(state.characterStates());
        if (StringUtils.hasText(characters)) {
            clauses.add("Character states: " + characters);
        }
        if (state.mustShow() != null && !state.mustShow().isEmpty()) {
            clauses.add("Must keep fully uncropped in frame: " + String.join(", ", state.mustShow()));
        }
        if (StringUtils.hasText(state.depthOfField())) {
            clauses.add("Depth of field: " + state.depthOfField().strip());
        }
        if (firstFrame && StringUtils.hasText(shot.getCoreChange())) {
            clauses.add("Hold opening readiness before the upcoming motion (" + shot.getCoreChange().strip() + ")");
        }
        clauses.add("Single cohesive frame, zero text, zero subtitles, zero split panels, zero pure-white studio backdrop");
        if (StringUtils.hasText(extraInstruction)) {
            clauses.add(extraInstruction.strip());
        }
        return String.join(". ", clauses) + ".";
    }

    /** 编译分模式高信号视频动作稿：将文本注意力集中在运镜、触发点、动作动词链、微表情与闭口约束上。 */
    private String compileVideoActionPrompt(
            StoryboardScene scene,
            SceneDirectingNotes sceneNotes,
            StoryboardShot shot,
            ShotContinuityState state,
            List<StoryboardDialogue> dialogues,
            ShotDriveMode driveMode,
            boolean nativeAudio,
            boolean chinese,
            String extraInstruction) {
        List<String> clauses = new ArrayList<>();
        NarrativeRealityMode reality = resolveRealityMode(scene, shot);
        StoryboardDialogue triggerDialogue = resolveTriggerDialogue(state.trigger(), dialogues);

        if (chinese) {
            if (driveMode == ShotDriveMode.FLF2V) {
                clauses.add("严格承接首帧起势并平滑过渡到尾帧终态，不擅自切镜或跳轴");
            } else if (driveMode == ShotDriveMode.I2V) {
                clauses.add("保持首帧人物形象、服装、场景与站位一致，单镜头连续推进不切镜");
            } else if (driveMode == ShotDriveMode.MOTION_REF) {
                clauses.add("保持首帧身份与构图，跟随动作参考完成肢体与运镜轨迹");
            }
            if (driveMode != ShotDriveMode.MOTION_REF && StringUtils.hasText(shot.getCameraMovement())) {
                clauses.add("运镜：" + shot.getCameraMovement().strip());
            }
            if (StringUtils.hasText(shot.getStartState())) {
                clauses.add("起势：" + shot.getStartState().strip());
            }
            if (state.trigger() != null && (StringUtils.hasText(state.trigger().cueText()) || state.trigger().cueOffsetMs() != null)) {
                clauses.add(formatTriggerZh(state.trigger()));
            }
            if (StringUtils.hasText(shot.getCoreChange())) {
                clauses.add("核心动作变化：" + shot.getCoreChange().strip());
            } else if (StringUtils.hasText(shot.getContent())) {
                clauses.add("动作内容：" + shot.getContent().strip());
            }
            if (StringUtils.hasText(shot.getEndState())) {
                clauses.add("结尾停驻：" + shot.getEndState().strip());
            }
            String actingHints = formatActingZh(state.characterStates(), driveMode);
            if (StringUtils.hasText(actingHints)) {
                clauses.add(actingHints);
            }
            if (state.constraints() != null && !state.constraints().isEmpty()) {
                clauses.add("严格约束：" + String.join("，", state.constraints()));
            }
            if (state.trigger() != null && Boolean.FALSE.equals(state.trigger().speakerVisible())) {
                clauses.add("画面中人物为听者，全程保持闭口不说话");
            }
            if (StringUtils.hasText(shot.getSoundEffect())) {
                clauses.add("环境与动作音：" + shot.getSoundEffect().strip());
            }
            if (nativeAudio) {
                String spoken = resolveSpokenLine(shot, triggerDialogue);
                boolean speakerInFrame = state.trigger() == null || !Boolean.FALSE.equals(state.trigger().speakerVisible());
                if (StringUtils.hasText(spoken) && speakerInFrame) {
                    String speaker = triggerDialogue != null && StringUtils.hasText(triggerDialogue.getSpeakerName())
                            ? triggerDialogue.getSpeakerName().strip()
                            : (state.trigger() != null && StringUtils.hasText(state.trigger().speakerName())
                                    ? state.trigger().speakerName().strip() : "画内说话者");
                    String tone = triggerDialogue != null && StringUtils.hasText(triggerDialogue.getDeliveryTone())
                            ? "（" + triggerDialogue.getDeliveryTone().strip() + "）" : "";
                    clauses.add(speaker + tone + "清晰开口说：“" + spoken + "”");
                }
            }
            List<String> exclusions = collectExclusions(sceneNotes, state, reality, false);
            if (!exclusions.isEmpty()) {
                clauses.add("禁止：" + String.join("、", exclusions));
            }
            if (StringUtils.hasText(extraInstruction)) {
                clauses.add(extraInstruction.strip());
            }
            return String.join("。", clauses) + "。";
        }

        if (driveMode == ShotDriveMode.FLF2V) {
            clauses.add("Smoothly animate from the starting frame into the ending frame in one continuous shot without abrupt cuts");
        } else if (driveMode == ShotDriveMode.I2V) {
            clauses.add("Preserve the starting frame's character appearance, costume, lighting, and blocking in one continuous unedited shot");
        }
        if (driveMode != ShotDriveMode.MOTION_REF && StringUtils.hasText(shot.getCameraMovement())) {
            clauses.add("Camera movement: " + shot.getCameraMovement().strip());
        }
        if (StringUtils.hasText(shot.getStartState())) {
            clauses.add("Opening state: " + shot.getStartState().strip());
        }
        if (StringUtils.hasText(shot.getCoreChange())) {
            clauses.add("Core action beat: " + shot.getCoreChange().strip());
        } else if (StringUtils.hasText(shot.getContent())) {
            clauses.add("Action: " + shot.getContent().strip());
        }
        if (StringUtils.hasText(shot.getEndState())) {
            clauses.add("Ending settle: " + shot.getEndState().strip());
        }
        if (state.constraints() != null && !state.constraints().isEmpty()) {
            clauses.add("Strict constraints: " + String.join("; ", state.constraints()));
        }
        if (state.trigger() != null && Boolean.FALSE.equals(state.trigger().speakerVisible())) {
            clauses.add("The visible listener keeps mouth closed and does not speak");
        }
        if (nativeAudio) {
            String spoken = resolveSpokenLine(shot, triggerDialogue);
            boolean speakerInFrame = state.trigger() == null || !Boolean.FALSE.equals(state.trigger().speakerVisible());
            if (StringUtils.hasText(spoken) && speakerInFrame) {
                clauses.add("On-screen character speaks clearly in original language: \"" + spoken + "\"");
            }
        }
        if (StringUtils.hasText(extraInstruction)) {
            clauses.add(extraInstruction.strip());
        }
        return String.join(". ", clauses) + ".";
    }

    /** 校验所选视频模型与当前驱动模式、秒数、首尾帧准备度的兼容性，不兼容时给出明确修正建议。 */
    private List<String> checkVideoModelCapabilities(
            StoryboardShot shot,
            ShotDriveMode driveMode,
            Integer requestedSeconds,
            Long configId,
            boolean nativeAudio,
            long userId) {
        List<String> warnings = new ArrayList<>();
        if ((driveMode == ShotDriveMode.I2V || driveMode == ShotDriveMode.FLF2V) && shot.getAdoptedFirstFrameId() == null) {
            warnings.add("当前为 " + driveMode + " 模式，但镜头尚未采纳首帧；请先审核并采纳首帧，不要静默退化为文生视频");
        }
        if (driveMode == ShotDriveMode.FLF2V && shot.getAdoptedLastFrameId() == null) {
            warnings.add("当前为首尾帧闭环（FLF2V）模式，尚未采纳尾帧；可补生成尾帧或改切为 I2V 首帧驱动");
        }
        if (driveMode == ShotDriveMode.MOTION_REF) {
            warnings.add("当前为动作参考（MOTION_REF）模式，提交时请确认目标供应商支持参考视频输入");
        }
        if (configId == null) {
            return warnings;
        }
        ImageGenerationOption option = videoConfigs.options(userId).stream()
                .filter(item -> Objects.equals(item.configId(), configId))
                .findFirst()
                .orElse(null);
        if (option == null || option.videoOutput() == null) {
            warnings.add("未找到对应视频模型配置或该配置已禁用，请核对自定义模型能力参数");
            return warnings;
        }
        VideoOutputOptions caps = option.videoOutput();
        int targetSec = requestedSeconds != null
                ? requestedSeconds
                : (shot.getGenerationDurationMs() != null && shot.getGenerationDurationMs() > 0
                        ? Math.max(1, Math.round(shot.getGenerationDurationMs() / 1000.0f))
                        : Math.max(4, Objects.requireNonNullElse(shot.getDurationSeconds(), 5)));
        if (targetSec < caps.minSeconds() || targetSec > caps.maxSeconds()) {
            warnings.add("模型 " + option.model() + " 支持时长为 " + caps.minSeconds() + "–" + caps.maxSeconds()
                    + " 秒，当前请求 " + targetSec + " 秒；请调整生成时长并在剪辑时通过 trimStartMs/trimEndMs 精确截取");
        }
        if (nativeAudio && !caps.supportsAudio()) {
            warnings.add("模型 " + option.model() + " 未声明支持原生音画输出，请切换支持音频的模型或改用独立配音路线");
        }
        return warnings;
    }

    /** 将领域驱动模式映射为底层供应商传输协议模式。 */
    public static VideoGenerationMode toProviderMode(ShotDriveMode driveMode) {
        if (driveMode == null) {
            return VideoGenerationMode.KEYFRAME;
        }
        return switch (driveMode) {
            case I2V, FLF2V -> VideoGenerationMode.KEYFRAME;
            case MOTION_REF, MULTI_REF -> VideoGenerationMode.REFERENCE;
            case TEXT -> VideoGenerationMode.TEXT;
        };
    }

    private static NarrativeRealityMode resolveRealityMode(StoryboardScene scene, StoryboardShot shot) {
        if (shot.getRealityMode() != null) {
            return shot.getRealityMode();
        }
        return scene != null && scene.getRealityMode() != null ? scene.getRealityMode() : NarrativeRealityMode.PHYSICAL;
    }

    private static StoryboardDialogue resolveTriggerDialogue(ShotTrigger trigger, List<StoryboardDialogue> dialogues) {
        if (trigger == null || trigger.dialogueId() == null || dialogues == null) {
            return null;
        }
        return dialogues.stream().filter(d -> Objects.equals(d.getId(), trigger.dialogueId())).findFirst().orElse(null);
    }

    private static String resolveSpokenLine(StoryboardShot shot, StoryboardDialogue triggerDialogue) {
        if (triggerDialogue != null && StringUtils.hasText(triggerDialogue.getSpokenText())) {
            return triggerDialogue.getSpokenText().strip();
        }
        return StringUtils.hasText(shot.getDialogue()) ? shot.getDialogue().strip() : null;
    }

    private static String formatTriggerZh(ShotTrigger trigger) {
        StringBuilder sb = new StringBuilder("动作触发：");
        if (trigger.cueOffsetMs() != null) {
            sb.append("约第 ").append(String.format(Locale.ROOT, "%.1f", trigger.cueOffsetMs() / 1000.0)).append(" 秒");
        }
        if (StringUtils.hasText(trigger.cueText())) {
            if (trigger.cueOffsetMs() != null) {
                sb.append("，");
            }
            sb.append("当").append(Boolean.FALSE.equals(trigger.speakerVisible()) ? "画外音" : "对白")
                    .append("说到“").append(trigger.cueText().strip()).append("”时触发");
        }
        return sb.toString();
    }

    private static String formatCharactersZh(List<CharacterShotState> states) {
        if (states == null || states.isEmpty()) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        for (CharacterShotState c : states) {
            List<String> detail = new ArrayList<>();
            if (StringUtils.hasText(c.assetName())) {
                detail.add(c.assetName().strip());
            }
            if (StringUtils.hasText(c.relativePosition())) {
                detail.add("位于" + c.relativePosition().strip());
            }
            if (StringUtils.hasText(c.relativeHeight())) {
                detail.add(c.relativeHeight().strip());
            }
            if (StringUtils.hasText(c.posture())) {
                detail.add(c.posture().strip());
            }
            if (StringUtils.hasText(c.facing())) {
                detail.add(c.facing().strip());
            }
            if (StringUtils.hasText(c.holdingHand()) || StringUtils.hasText(c.propName()) || StringUtils.hasText(c.propState())) {
                String hand = StringUtils.hasText(c.holdingHand()) ? c.holdingHand().strip() : "";
                String prop = StringUtils.hasText(c.propName()) ? c.propName().strip() : "";
                String pState = StringUtils.hasText(c.propState()) ? "（" + c.propState().strip() + "）" : "";
                detail.add((hand + prop + pState).strip());
            }
            if (StringUtils.hasText(c.expression())) {
                detail.add(c.expression().strip());
            }
            if (!detail.isEmpty()) {
                parts.add(String.join("，", detail));
            }
        }
        return String.join("；", parts);
    }

    private static String formatActingZh(List<CharacterShotState> states, ShotDriveMode driveMode) {
        if (states == null || states.isEmpty()) {
            return "";
        }
        // I2V / FLF2V 模式下仅输出表情、持物与朝向等动态相关信息，不重述静态外貌设定。
        boolean compact = driveMode == ShotDriveMode.I2V || driveMode == ShotDriveMode.FLF2V;
        List<String> lines = new ArrayList<>();
        for (CharacterShotState c : states) {
            List<String> seg = new ArrayList<>();
            if (StringUtils.hasText(c.relativePosition())) {
                seg.add(c.relativePosition().strip());
            }
            if (StringUtils.hasText(c.assetName())) {
                seg.add(c.assetName().strip());
            }
            if (!compact && StringUtils.hasText(c.posture())) {
                seg.add(c.posture().strip());
            }
            if (StringUtils.hasText(c.facing())) {
                seg.add(c.facing().strip());
            }
            if (StringUtils.hasText(c.holdingHand()) && StringUtils.hasText(c.propState())) {
                seg.add(c.holdingHand().strip() + c.propState().strip());
            }
            if (StringUtils.hasText(c.expression())) {
                seg.add(c.expression().strip());
            }
            if (!seg.isEmpty()) {
                lines.add(String.join("，", seg));
            }
        }
        return lines.isEmpty() ? "" : "主体表演：" + String.join("；", lines);
    }

    private static List<String> collectExclusions(
            SceneDirectingNotes sceneNotes,
            ShotContinuityState state,
            NarrativeRealityMode reality,
            boolean keyframe) {
        List<String> exclusions = new ArrayList<>();
        if (sceneNotes != null && sceneNotes.explicitExclusions() != null) {
            sceneNotes.explicitExclusions().stream().filter(StringUtils::hasText).map(String::strip).forEach(exclusions::add);
        }
        if (reality == NarrativeRealityMode.PHYSICAL) {
            exclusions.add("无依据的神魂虚影、黑虚空光柱或满屏符文");
        }
        if (keyframe) {
            exclusions.add("字幕、文字、分格拼图、纯白棚拍底");
        } else {
            exclusions.add("镜内无理由硬切、闪白转场、字幕水印");
        }
        return exclusions.stream().distinct().toList();
    }
}
