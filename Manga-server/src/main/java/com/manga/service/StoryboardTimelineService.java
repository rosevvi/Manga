package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.enums.LipSyncStatus;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.enums.TimelineExportStatus;
import com.manga.common.enums.TimelineTrackType;
import com.manga.common.exception.BusinessException;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TimelineBuildRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TimelineClipUpsert;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TimelineClipView;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TimelineExportRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TimelineSaveRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TimelineTrackUpsert;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TimelineTrackView;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TimelineView;
import com.manga.dto.directing.StoryboardDirectingModels.TimelineMixConfig;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.MangaProject;
import com.manga.entity.StoryboardDialogue;
import com.manga.entity.StoryboardScene;
import com.manga.entity.StoryboardShot;
import com.manga.entity.StoryboardShotTake;
import com.manga.entity.Timeline;
import com.manga.entity.TimelineClip;
import com.manga.entity.TimelineTrack;
import com.manga.repository.StoryboardDirectingRepository;
import com.manga.repository.TimelineRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * P4 多轨精剪时间线与服务端 FFmpeg 自动成片服务：
 * 支持一键从导演场次装配视频主轨（自动优先选用已完成的口型同步版本并保留每条候选的独立裁切区间）、
 * 独立跨镜对白干声轨（J/L-Cut）、音效轨、自动闪避 BGM 轨与 SRT 字幕轨，并触发 FFmpeg 渲染或导出脚本生成。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class StoryboardTimelineService {

    private final TimelineRepository timelineRepository;
    private final StoryboardDirectingRepository directingRepository;
    private final ProjectService projectService;
    private final ProjectRevisionService revisionService;
    private final MediaStorageService mediaStorageService;
    private final FfmpegTimelineExporter ffmpegExporter;
    private final StoryboardAudioDurationProbe durationProbe;
    private final ChangeSetCodec codec;

    /**
     * 查询项目（及可选场次）下的多轨时间线列表（单表批量装配，零多表联查）。
     *
     * @param projectId 项目主键
     * @param sceneId 可选导演场次主键
     * @param userId 当前登录用户主键
     * @return 多轨时间线完整视图列表
     */
    @Transactional(readOnly = true)
    public List<TimelineView> listTimelines(long projectId, Long sceneId, long userId) {
        MangaProject project = projectService.requireAccessibleProject(projectId, userId);
        List<Timeline> timelines = timelineRepository.findTimelines(projectId, sceneId);
        if (timelines.isEmpty()) {
            return List.of();
        }
        List<Long> timelineIds = timelines.stream().map(Timeline::getId).toList();
        Map<Long, List<TimelineTrack>> tracksByTl = timelineRepository.findTracksByTimelines(projectId, timelineIds)
                .stream().collect(Collectors.groupingBy(TimelineTrack::getTimelineId));
        Map<Long, List<TimelineClip>> clipsByTl = timelineRepository.findClipsByTimelines(projectId, timelineIds)
                .stream().collect(Collectors.groupingBy(TimelineClip::getTimelineId));
        return timelines.stream()
                .map(tl -> toTimelineView(tl, tracksByTl.getOrDefault(tl.getId(), List.of()),
                        clipsByTl.getOrDefault(tl.getId(), List.of()), project.getOwnerUserId()))
                .toList();
    }

    /**
     * 查询单条多轨时间线完整详情。
     *
     * @param projectId 项目主键
     * @param timelineId 时间线主键
     * @param userId 当前登录用户主键
     * @return 时间线完整视图
     */
    @Transactional(readOnly = true)
    public TimelineView getTimeline(long projectId, long timelineId, long userId) {
        MangaProject project = projectService.requireAccessibleProject(projectId, userId);
        Timeline timeline = requireTimeline(projectId, timelineId);
        List<TimelineTrack> tracks = timelineRepository.findTracks(projectId, timelineId);
        List<TimelineClip> clips = timelineRepository.findClips(projectId, timelineId);
        return toTimelineView(timeline, tracks, clips, project.getOwnerUserId());
    }

    /**
     * 从指定导演场次一键自动装配 5 轨精剪时间线（VIDEO / DIALOGUE / SFX / BGM / SUBTITLE）：
     * 视频片段优先使用已采纳候选视频的口型同步版（若已 READY）并忠实继承其独立裁切点 {@code trimStartMs}/{@code trimEndMs}；
     * 对白片段忠实继承场次独立对白时间偏移（保留 J-Cut / L-Cut 跨镜落点）。
     *
     * @param projectId 项目主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 装配请求
     * @return 新建的多轨时间线完整视图
     */
    @Transactional
    public TimelineView buildFromScene(long projectId, long userId, String actor, TimelineBuildRequest request) {
        MangaProject project = revisionService.lock(projectId, userId);
        StoryboardScene scene = directingRepository.findScene(projectId, request.sceneId())
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_SCENE_NOT_FOUND, HttpStatus.NOT_FOUND));

        List<StoryboardShot> shots = directingRepository.findShotsByScenes(projectId, List.of(scene.getId()));
        List<StoryboardDialogue> dialogues = directingRepository.findDialogues(projectId, scene.getId());
        List<Long> shotIds = shots.stream().map(StoryboardShot::getId).toList();
        List<StoryboardShotTake> allTakes = directingRepository.findTakesByShots(projectId, shotIds);
        Map<Long, StoryboardShotTake> takeById = allTakes.stream()
                .collect(Collectors.toMap(StoryboardShotTake::getId, Function.identity(), (l, r) -> l));
        List<Long> artifactIds = allTakes.stream()
                .flatMap(t -> java.util.stream.Stream.of(t.getArtifactId(), t.getLipsyncArtifactId()))
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, CreativeArtifact> artifactsById = directingRepository.findArtifactsByIds(artifactIds);

        TimelineMixConfig mixConfig = (request.mixConfig() == null ? TimelineMixConfig.defaults() : request.mixConfig()).normalized();
        int fps = Objects.requireNonNullElse(request.fps(), 24);
        int width = Objects.requireNonNullElse(request.width(), 1920);
        int height = Objects.requireNonNullElse(request.height(), 1080);

        Timeline timeline = Timeline.builder()
                .projectId(projectId)
                .sceneId(scene.getId())
                .chapterId(scene.getChapterId())
                .title(StringUtils.hasText(request.title()) ? request.title().strip() : scene.getTitle() + " · 精剪时间线")
                .fps(fps)
                .width(width)
                .height(height)
                .totalDurationMs(0)
                .mixConfigJson(codec.write(mixConfig))
                .exportStatus(TimelineExportStatus.DRAFT)
                .createdBy(actor)
                .updatedBy(actor)
                .build();
        timelineRepository.insertTimeline(timeline);

        TimelineTrack videoTrack = insertTrack(projectId, timeline.getId(), TimelineTrackType.VIDEO, "视频主轨 V1", 1, BigDecimal.ZERO, false);
        TimelineTrack dialogueTrack = insertTrack(projectId, timeline.getId(), TimelineTrackType.DIALOGUE, "角色对白轨 A1", 2, BigDecimal.ZERO, false);
        TimelineTrack sfxTrack = insertTrack(projectId, timeline.getId(), TimelineTrackType.SFX, "环境音效轨 A2", 3, BigDecimal.valueOf(-3.0), false);
        TimelineTrack bgmTrack = insertTrack(projectId, timeline.getId(), TimelineTrackType.BGM, "背景音乐轨 A3（对白闪避）", 4, BigDecimal.valueOf(-10.0), true);
        TimelineTrack subtitleTrack = insertTrack(projectId, timeline.getId(), TimelineTrackType.SUBTITLE, "中文字幕轨 S1", 5, BigDecimal.ZERO, false);

        int cursorMs = 0;
        int videoOrder = 1;
        int sfxOrder = 1;
        for (StoryboardShot shot : shots) {
            StoryboardShotTake adoptedTake = shot.getAdoptedTakeId() == null ? null : takeById.get(shot.getAdoptedTakeId());
            int trimStart = adoptedTake == null ? 0 : Objects.requireNonNullElse(adoptedTake.getTrimStartMs(), 0);
            Integer trimEnd = adoptedTake == null ? null : adoptedTake.getTrimEndMs();
            int clipDurationMs = resolveShotTimelineDurationMs(shot, adoptedTake);

            Long artifactId = null;
            String mediaUrl = null;
            if (adoptedTake != null) {
                boolean useLipSync = adoptedTake.getLipsyncStatus() == LipSyncStatus.READY
                        && StringUtils.hasText(adoptedTake.getLipsyncMediaUrl());
                if (useLipSync) {
                    artifactId = adoptedTake.getLipsyncArtifactId();
                    mediaUrl = adoptedTake.getLipsyncMediaUrl();
                } else {
                    artifactId = adoptedTake.getArtifactId();
                    CreativeArtifact art = artifactId == null ? null : artifactsById.get(artifactId);
                    mediaUrl = art != null && StringUtils.hasText(art.getUrl()) ? art.getUrl() : adoptedTake.getMediaUrl();
                }
            }

            timelineRepository.insertClip(TimelineClip.builder()
                    .projectId(projectId)
                    .timelineId(timeline.getId())
                    .trackId(videoTrack.getId())
                    .shotId(shot.getId())
                    .takeId(adoptedTake == null ? null : adoptedTake.getId())
                    .artifactId(artifactId)
                    .mediaUrl(mediaUrl)
                    .timelineStartMs(cursorMs)
                    .timelineEndMs(cursorMs + clipDurationMs)
                    .sourceTrimStartMs(trimStart)
                    .sourceTrimEndMs(trimEnd)
                    .gainDb(BigDecimal.ZERO)
                    .fadeInMs(0)
                    .fadeOutMs(0)
                    .textContent(shot.getShotNumber() + " " + Objects.toString(shot.getTitle(), ""))
                    .sortOrder(videoOrder++)
                    .build());

            if (StringUtils.hasText(shot.getSoundEffect())) {
                timelineRepository.insertClip(TimelineClip.builder()
                        .projectId(projectId)
                        .timelineId(timeline.getId())
                        .trackId(sfxTrack.getId())
                        .shotId(shot.getId())
                        .timelineStartMs(cursorMs)
                        .timelineEndMs(cursorMs + clipDurationMs)
                        .sourceTrimStartMs(0)
                        .gainDb(BigDecimal.ZERO)
                        .fadeInMs(150)
                        .fadeOutMs(200)
                        .textContent(shot.getSoundEffect().strip())
                        .sortOrder(sfxOrder++)
                        .build());
            }
            cursorMs += clipDurationMs;
        }

        int dlgCursor = 0;
        int dlgOrder = 1;
        int subOrder = 1;
        for (StoryboardDialogue dlg : dialogues) {
            int durationMs = dlg.getActualDurationMs() != null && dlg.getActualDurationMs() > 0
                    ? dlg.getActualDurationMs()
                    : (dlg.getStartOffsetMs() != null && dlg.getEndOffsetMs() != null && dlg.getEndOffsetMs() > dlg.getStartOffsetMs()
                            ? dlg.getEndOffsetMs() - dlg.getStartOffsetMs()
                            : durationProbe.estimateDurationByText(dlg.getSpokenText()));
            int startMs = dlg.getStartOffsetMs() != null ? dlg.getStartOffsetMs() : dlgCursor;
            int endMs = dlg.getEndOffsetMs() != null && dlg.getEndOffsetMs() > startMs
                    ? dlg.getEndOffsetMs() : startMs + durationMs;

            timelineRepository.insertClip(TimelineClip.builder()
                    .projectId(projectId)
                    .timelineId(timeline.getId())
                    .trackId(dialogueTrack.getId())
                    .dialogueId(dlg.getId())
                    .artifactId(dlg.getAudioArtifactId())
                    .mediaUrl(dlg.getAudioUrl())
                    .timelineStartMs(startMs)
                    .timelineEndMs(endMs)
                    .sourceTrimStartMs(0)
                    .gainDb(BigDecimal.ZERO)
                    .fadeInMs(30)
                    .fadeOutMs(50)
                    .textContent((StringUtils.hasText(dlg.getSpeakerName()) ? dlg.getSpeakerName() + "：" : "") + dlg.getSpokenText())
                    .sortOrder(dlgOrder++)
                    .build());

            timelineRepository.insertClip(TimelineClip.builder()
                    .projectId(projectId)
                    .timelineId(timeline.getId())
                    .trackId(subtitleTrack.getId())
                    .dialogueId(dlg.getId())
                    .timelineStartMs(startMs)
                    .timelineEndMs(endMs)
                    .sourceTrimStartMs(0)
                    .gainDb(BigDecimal.ZERO)
                    .fadeInMs(0)
                    .fadeOutMs(0)
                    .textContent(dlg.getSpokenText())
                    .sortOrder(subOrder++)
                    .build());

            dlgCursor = Math.max(dlgCursor, endMs + 250);
        }

        int totalMs = Math.max(cursorMs, dlgCursor);
        if (StringUtils.hasText(request.bgmMediaUrl()) && totalMs > 0) {
            timelineRepository.insertClip(TimelineClip.builder()
                    .projectId(projectId)
                    .timelineId(timeline.getId())
                    .trackId(bgmTrack.getId())
                    .mediaUrl(mediaStorageService.normalizeStoredMediaReference(request.bgmMediaUrl()))
                    .timelineStartMs(0)
                    .timelineEndMs(totalMs)
                    .sourceTrimStartMs(0)
                    .gainDb(BigDecimal.ZERO)
                    .fadeInMs(800)
                    .fadeOutMs(1200)
                    .textContent("场次背景音乐")
                    .sortOrder(1)
                    .build());
        }

        timeline.setTotalDurationMs(totalMs);
        timeline.setUpdatedBy(actor);
        timelineRepository.updateTimelineMeta(timeline, projectId);
        log.info("Multi-track timeline built from scene projectId={} sceneId={} timelineId={} totalDurationMs={}",
                projectId, scene.getId(), timeline.getId(), totalMs);
        return getTimeline(projectId, timeline.getId(), userId);
    }

    /**
     * 全量保存用户精剪调整后的多轨布局（支持自由移动 J/L-Cut 落点、裁切点、音量增益、淡入淡出、BGM 闪避与字幕文案）。
     *
     * @param projectId 项目主键
     * @param timelineId 时间线主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 保存请求
     * @return 更新后的时间线完整视图
     */
    @Transactional
    public TimelineView saveTimeline(
            long projectId, long timelineId, long userId, String actor, TimelineSaveRequest request) {
        revisionService.lock(projectId, userId);
        Timeline existing = requireTimeline(projectId, timelineId);

        TimelineMixConfig mixConfig = (request.mixConfig() == null
                ? parseMixConfig(existing.getMixConfigJson()) : request.mixConfig()).normalized();

        timelineRepository.clearTracksAndClips(projectId, timelineId);
        int maxEndMs = 0;
        int trackOrder = 1;
        for (TimelineTrackUpsert trackReq : request.tracks()) {
            TimelineTrack track = insertTrack(
                    projectId,
                    timelineId,
                    trackReq.trackType(),
                    trackReq.name().strip(),
                    trackOrder++,
                    toDecimal(trackReq.volumeDb(), 0.0),
                    Boolean.TRUE.equals(trackReq.duckingEnabled()));
            if (Boolean.TRUE.equals(trackReq.muted())) {
                track.setMuted(true);
            }
            int clipOrder = 1;
            for (TimelineClipUpsert clipReq : trackReq.clips()) {
                if (clipReq.timelineEndMs() <= clipReq.timelineStartMs()) {
                    throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.BAD_REQUEST);
                }
                int srcStart = Objects.requireNonNullElse(clipReq.sourceTrimStartMs(), 0);
                if (clipReq.sourceTrimEndMs() != null && clipReq.sourceTrimEndMs() <= srcStart) {
                    throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.BAD_REQUEST);
                }
                maxEndMs = Math.max(maxEndMs, clipReq.timelineEndMs());
                timelineRepository.insertClip(TimelineClip.builder()
                        .projectId(projectId)
                        .timelineId(timelineId)
                        .trackId(track.getId())
                        .shotId(clipReq.shotId())
                        .takeId(clipReq.takeId())
                        .dialogueId(clipReq.dialogueId())
                        .artifactId(clipReq.artifactId())
                        .mediaUrl(StringUtils.hasText(clipReq.mediaUrl())
                                ? mediaStorageService.normalizeStoredMediaReference(clipReq.mediaUrl()) : null)
                        .timelineStartMs(clipReq.timelineStartMs())
                        .timelineEndMs(clipReq.timelineEndMs())
                        .sourceTrimStartMs(srcStart)
                        .sourceTrimEndMs(clipReq.sourceTrimEndMs())
                        .gainDb(toDecimal(clipReq.gainDb(), 0.0))
                        .fadeInMs(Objects.requireNonNullElse(clipReq.fadeInMs(), 0))
                        .fadeOutMs(Objects.requireNonNullElse(clipReq.fadeOutMs(), 0))
                        .textContent(StringUtils.hasText(clipReq.textContent()) ? clipReq.textContent().strip() : null)
                        .sortOrder(clipOrder++)
                        .build());
            }
        }

        existing.setTitle(request.title().strip());
        existing.setFps(Objects.requireNonNullElse(request.fps(), Objects.requireNonNullElse(existing.getFps(), 24)));
        existing.setWidth(Objects.requireNonNullElse(request.width(), Objects.requireNonNullElse(existing.getWidth(), 1920)));
        existing.setHeight(Objects.requireNonNullElse(request.height(), Objects.requireNonNullElse(existing.getHeight(), 1080)));
        existing.setTotalDurationMs(maxEndMs);
        existing.setMixConfigJson(codec.write(mixConfig));
        existing.setUpdatedBy(actor);
        timelineRepository.updateTimelineMeta(existing, projectId);
        return getTimeline(projectId, timelineId, userId);
    }

    /**
     * 触发服务端 FFmpeg 多轨成片合成导出（含 EBU R128 响度归一化、BGM 闪避与 SRT 字幕压制）；
     * 若宿主未安装 FFmpeg，则自动持久化完整可执行脚本与 SRT 字幕（状态 {@code SCRIPT_ONLY}）。
     *
     * @param projectId 项目主键
     * @param timelineId 时间线主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 导出选项
     * @return 更新后的时间线完整视图（含成片预览 URL、FFmpeg 命令脚本与 SRT）
     */
    @Transactional
    public TimelineView exportTimeline(
            long projectId, long timelineId, long userId, String actor, TimelineExportRequest request) {
        revisionService.lock(projectId, userId);
        Timeline timeline = requireTimeline(projectId, timelineId);
        TimelineMixConfig mixConfig = (request != null && request.mixConfig() != null
                ? request.mixConfig() : parseMixConfig(timeline.getMixConfigJson())).normalized();
        if (request != null && request.mixConfig() != null) {
            timeline.setMixConfigJson(codec.write(mixConfig));
            timeline.setUpdatedBy(actor);
            timelineRepository.updateTimelineMeta(timeline, projectId);
        }

        List<TimelineTrack> tracks = timelineRepository.findTracks(projectId, timelineId);
        List<TimelineClip> clips = timelineRepository.findClips(projectId, timelineId);
        boolean scriptOnly = request != null && Boolean.TRUE.equals(request.scriptOnly());

        FfmpegTimelineExporter.TimelineExportResult result =
                ffmpegExporter.export(timeline, tracks, clips, mixConfig, scriptOnly);
        timelineRepository.updateExportResult(
                projectId, timelineId, result.status(), null,
                result.exportedMediaUrl(), result.exportScript(), result.diagnosticMessage(), actor);
        return getTimeline(projectId, timelineId, userId);
    }

    /** 删除指定时间线。 */
    @Transactional
    public void deleteTimeline(long projectId, long timelineId, long userId) {
        revisionService.lock(projectId, userId);
        requireTimeline(projectId, timelineId);
        timelineRepository.deleteTimeline(projectId, timelineId);
    }

    private TimelineTrack insertTrack(
            long projectId, long timelineId, TimelineTrackType type, String name, int sortOrder,
            BigDecimal volumeDb, boolean duckingEnabled) {
        return timelineRepository.insertTrack(TimelineTrack.builder()
                .projectId(projectId)
                .timelineId(timelineId)
                .trackType(type)
                .name(name)
                .sortOrder(sortOrder)
                .volumeDb(volumeDb)
                .muted(false)
                .duckingEnabled(duckingEnabled)
                .build());
    }

    private TimelineView toTimelineView(
            Timeline timeline, List<TimelineTrack> tracks, List<TimelineClip> clips, long ownerUserId) {
        Map<Long, List<TimelineClip>> clipsByTrack = clips.stream()
                .collect(Collectors.groupingBy(TimelineClip::getTrackId));
        List<TimelineTrackView> trackViews = tracks.stream().map(track -> {
            List<TimelineClipView> clipViews = clipsByTrack.getOrDefault(track.getId(), List.of()).stream()
                    .map(clip -> new TimelineClipView(
                            clip.getId(),
                            clip.getTrackId(),
                            clip.getShotId(),
                            clip.getTakeId(),
                            clip.getDialogueId(),
                            clip.getArtifactId(),
                            clip.getMediaUrl(),
                            resolveClipPreview(track.getTrackType(), clip, ownerUserId),
                            Objects.requireNonNullElse(clip.getTimelineStartMs(), 0),
                            Objects.requireNonNullElse(clip.getTimelineEndMs(), 0),
                            Objects.requireNonNullElse(clip.getSourceTrimStartMs(), 0),
                            clip.getSourceTrimEndMs(),
                            clip.getGainDb() == null ? 0.0 : clip.getGainDb().doubleValue(),
                            Objects.requireNonNullElse(clip.getFadeInMs(), 0),
                            Objects.requireNonNullElse(clip.getFadeOutMs(), 0),
                            clip.getTextContent(),
                            Objects.requireNonNullElse(clip.getSortOrder(), 1)))
                    .toList();
            return new TimelineTrackView(
                    track.getId(),
                    track.getTrackType(),
                    track.getName(),
                    Objects.requireNonNullElse(track.getSortOrder(), 1),
                    track.getVolumeDb() == null ? 0.0 : track.getVolumeDb().doubleValue(),
                    Boolean.TRUE.equals(track.getMuted()),
                    Boolean.TRUE.equals(track.getDuckingEnabled()),
                    clipViews);
        }).toList();

        String srtContent = ffmpegExporter.buildSrtSubtitles(tracks, clips);
        String exportedPreview = StringUtils.hasText(timeline.getExportedMediaUrl())
                ? mediaStorageService.previewGeneratedMedia(timeline.getExportedMediaUrl()) : null;
        return new TimelineView(
                timeline.getId(),
                timeline.getProjectId(),
                timeline.getSceneId(),
                timeline.getChapterId(),
                timeline.getTitle(),
                Objects.requireNonNullElse(timeline.getFps(), 24),
                Objects.requireNonNullElse(timeline.getWidth(), 1920),
                Objects.requireNonNullElse(timeline.getHeight(), 1080),
                Objects.requireNonNullElse(timeline.getTotalDurationMs(), 0),
                parseMixConfig(timeline.getMixConfigJson()),
                Objects.requireNonNullElse(timeline.getExportStatus(), TimelineExportStatus.DRAFT),
                timeline.getExportedArtifactId(),
                timeline.getExportedMediaUrl(),
                exportedPreview,
                timeline.getExportScript(),
                srtContent,
                timeline.getExportError(),
                ffmpegExporter.isFfmpegAvailable(),
                trackViews,
                timeline.getCreatedAt(),
                timeline.getUpdatedAt());
    }

    private String resolveClipPreview(TimelineTrackType type, TimelineClip clip, long ownerUserId) {
        if (!StringUtils.hasText(clip.getMediaUrl())) {
            return null;
        }
        if (type == TimelineTrackType.DIALOGUE || type == TimelineTrackType.SFX || type == TimelineTrackType.BGM) {
            return clip.getArtifactId() != null
                    ? mediaStorageService.previewGeneratedMedia(clip.getMediaUrl())
                    : mediaStorageService.previewUserAudio(clip.getMediaUrl(), ownerUserId);
        }
        return clip.getArtifactId() != null
                ? mediaStorageService.previewGeneratedMedia(clip.getMediaUrl())
                : mediaStorageService.previewUserImage(clip.getMediaUrl(), ownerUserId);
    }

    private static int resolveShotTimelineDurationMs(StoryboardShot shot, StoryboardShotTake adoptedTake) {
        if (adoptedTake != null) {
            int start = Objects.requireNonNullElse(adoptedTake.getTrimStartMs(), 0);
            if (adoptedTake.getTrimEndMs() != null && adoptedTake.getTrimEndMs() > start) {
                return adoptedTake.getTrimEndMs() - start;
            }
        }
        if (shot.getEditDurationMs() != null && shot.getEditDurationMs() > 0) {
            return shot.getEditDurationMs();
        }
        if (adoptedTake != null && adoptedTake.getGenerationSeconds() != null && adoptedTake.getGenerationSeconds() > 0) {
            return adoptedTake.getGenerationSeconds() * 1000;
        }
        int sec = Objects.requireNonNullElse(shot.getDurationSeconds(), 4);
        return Math.max(1500, sec * 1000);
    }

    private TimelineMixConfig parseMixConfig(String json) {
        if (!StringUtils.hasText(json)) {
            return TimelineMixConfig.defaults();
        }
        try {
            TimelineMixConfig parsed = codec.read(json, TimelineMixConfig.class);
            return parsed == null ? TimelineMixConfig.defaults() : parsed.normalized();
        } catch (RuntimeException ignored) {
            return TimelineMixConfig.defaults();
        }
    }

    private static BigDecimal toDecimal(Double value, double fallback) {
        return BigDecimal.valueOf(value == null ? fallback : value).setScale(2, RoundingMode.HALF_UP);
    }

    private Timeline requireTimeline(long projectId, long timelineId) {
        return timelineRepository.findTimeline(projectId, timelineId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_TIMELINE_NOT_FOUND, HttpStatus.NOT_FOUND));
    }
}
