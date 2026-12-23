package com.manga.service;

import com.manga.common.enums.TimelineExportStatus;
import com.manga.common.enums.TimelineTrackType;
import com.manga.dto.directing.StoryboardDirectingModels.TimelineMixConfig;
import com.manga.entity.Timeline;
import com.manga.entity.TimelineClip;
import com.manga.entity.TimelineTrack;
import com.manga.service.storage.GeneratedMediaFormat;
import com.manga.service.storage.GeneratedMediaReference;
import com.manga.service.storage.LocalStorageStrategy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * P4 服务端 FFmpeg 多轨成片编译与自动导出引擎：
 * 统一负责视频独立裁切拼接、J/L-Cut 跨镜对白偏移（{@code adelay}）、EBU R128 响度归一化（{@code loudnorm}）、
 * 对白触发 BGM 自动闪避（{@code sidechaincompress}）以及标准 SRT 字幕生成与可选硬烧录。
 * 当宿主环境未安装 {@code ffmpeg} 时，无损回落为 {@code SCRIPT_ONLY} 并输出完整可执行的命令脚本与 SRT 字幕。
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class FfmpegTimelineExporter {

    private final MediaStorageService mediaStorageService;
    private final LocalStorageStrategy localStorageStrategy;
    private final AtomicReference<Boolean> ffmpegAvailableCache = new AtomicReference<>();

    /**
     * 检测当前服务端运行环境是否安装可用 {@code ffmpeg} 命令行工具（带进程级缓存）。
     *
     * @return 是否可执行本地 FFmpeg 渲染
     */
    public boolean isFfmpegAvailable() {
        Boolean cached = ffmpegAvailableCache.get();
        if (cached != null) {
            return cached;
        }
        boolean available = false;
        try {
            Process process = new ProcessBuilder("ffmpeg", "-version")
                    .redirectErrorStream(true)
                    .start();
            if (process.waitFor(3, TimeUnit.SECONDS)) {
                available = process.exitValue() == 0;
            } else {
                process.destroyForcibly();
            }
        } catch (Exception ignored) {
            available = false;
        }
        ffmpegAvailableCache.compareAndSet(null, available);
        return available;
    }

    /**
     * 根据时间线字幕轨（或回退对白轨）生成标准 UTF-8 SRT 字幕文本。
     *
     * @param tracks 轨道列表
     * @param clips 全部片段列表
     * @return 标准 SRT 文本（无字幕条目时返回空字符串）
     */
    public String buildSrtSubtitles(List<TimelineTrack> tracks, List<TimelineClip> clips) {
        Map<Long, TimelineTrack> trackById = new LinkedHashMap<>();
        for (TimelineTrack track : tracks) {
            trackById.put(track.getId(), track);
        }
        List<TimelineClip> subtitleClips = clips.stream()
                .filter(c -> {
                    TimelineTrack t = trackById.get(c.getTrackId());
                    return t != null && !Boolean.TRUE.equals(t.getMuted())
                            && t.getTrackType() == TimelineTrackType.SUBTITLE
                            && StringUtils.hasText(c.getTextContent());
                })
                .sorted(Comparator.comparingInt(c -> Objects.requireNonNullElse(c.getTimelineStartMs(), 0)))
                .toList();
        if (subtitleClips.isEmpty()) {
            subtitleClips = clips.stream()
                    .filter(c -> {
                        TimelineTrack t = trackById.get(c.getTrackId());
                        return t != null && !Boolean.TRUE.equals(t.getMuted())
                                && t.getTrackType() == TimelineTrackType.DIALOGUE
                                && StringUtils.hasText(c.getTextContent());
                    })
                    .sorted(Comparator.comparingInt(c -> Objects.requireNonNullElse(c.getTimelineStartMs(), 0)))
                    .toList();
        }
        StringBuilder srt = new StringBuilder();
        int index = 1;
        for (TimelineClip clip : subtitleClips) {
            int startMs = Math.max(0, Objects.requireNonNullElse(clip.getTimelineStartMs(), 0));
            int endMs = Math.max(startMs + 400, Objects.requireNonNullElse(clip.getTimelineEndMs(), startMs + 2000));
            srt.append(index++).append('\n')
                    .append(formatSrtTimestamp(startMs)).append(" --> ").append(formatSrtTimestamp(endMs)).append('\n')
                    .append(clip.getTextContent().strip()).append("\n\n");
        }
        return srt.toString();
    }

    /**
     * 编译多轨时间线导出计划，并在宿主可用且请求允许时自动执行服务端 FFmpeg 成片渲染与入库。
     *
     * @param timeline 时间线主记录
     * @param tracks 轨道列表
     * @param clips 全部片段
     * @param mixConfig 混音与字幕压制参数
     * @param scriptOnly 是否仅生成可执行脚本与 SRT 而不执行本地渲染
     * @return 导出执行结果（READY / SCRIPT_ONLY / FAILED）
     */
    public TimelineExportResult export(
            Timeline timeline,
            List<TimelineTrack> tracks,
            List<TimelineClip> clips,
            TimelineMixConfig mixConfig,
            boolean scriptOnly) {
        TimelineMixConfig cfg = (mixConfig == null ? TimelineMixConfig.defaults() : mixConfig).normalized();
        String srt = buildSrtSubtitles(tracks, clips);
        CompiledFfmpegPlan plan = compilePlan(timeline, tracks, clips, cfg, srt, "subtitles.srt", "export_output.mp4");

        if (plan.videoInputCount() == 0) {
            return new TimelineExportResult(
                    TimelineExportStatus.SCRIPT_ONLY,
                    null,
                    plan.shellCommand(),
                    srt,
                    "当前时间线视频轨暂无可渲染的已采纳视频片段，已生成参考导出脚本模板");
        }
        if (scriptOnly) {
            return new TimelineExportResult(
                    TimelineExportStatus.SCRIPT_ONLY,
                    null,
                    plan.shellCommand(),
                    srt,
                    "已按要求生成完整 FFmpeg filter_complex 导出命令与 SRT 字幕（未触发本地渲染）");
        }
        if (!isFfmpegAvailable()) {
            return new TimelineExportResult(
                    TimelineExportStatus.SCRIPT_ONLY,
                    null,
                    plan.shellCommand(),
                    srt,
                    "当前服务器未检测到 ffmpeg 可执行程序；已生成完整可复现的 FFmpeg 多轨混音命令与 SRT 字幕，下载后可直接本地一键合片");
        }
        if (!plan.allInputsLocallyResolved()) {
            return new TimelineExportResult(
                    TimelineExportStatus.SCRIPT_ONLY,
                    null,
                    plan.shellCommand(),
                    srt,
                    "部分媒体片段为外部远端链接，未直接触发服务端本地转码；已生成完整 FFmpeg 导出命令与 SRT 字幕");
        }

        // 宿主已安装 FFmpeg 且全部素材位于本地存储：执行真实合片并转存为平台产物
        Path workDir = null;
        try {
            workDir = Files.createTempDirectory("manga-tl-export-" + timeline.getId() + "-");
            Path srtFile = workDir.resolve("subtitles.srt");
            if (StringUtils.hasText(srt)) {
                Files.writeString(srtFile, srt, StandardCharsets.UTF_8);
            }
            Path outputMp4 = workDir.resolve("final.mp4");
            CompiledFfmpegPlan execPlan = compilePlan(
                    timeline, tracks, clips, cfg, srt,
                    escapeFfmpegFilterPath(srtFile.toAbsolutePath().toString()),
                    outputMp4.toAbsolutePath().toString());

            Process process = new ProcessBuilder(execPlan.commandArgs())
                    .directory(workDir.toFile())
                    .redirectErrorStream(true)
                    .start();
            StringBuilder outputLog = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (outputLog.length() < 4000) {
                        outputLog.append(line).append('\n');
                    }
                }
            }
            boolean finished = process.waitFor(180, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return new TimelineExportResult(TimelineExportStatus.FAILED, null, plan.shellCommand(), srt,
                        "FFmpeg 导出超时（>180s），已中止进程");
            }
            if (process.exitValue() != 0 || !Files.isRegularFile(outputMp4) || Files.size(outputMp4) == 0) {
                return new TimelineExportResult(TimelineExportStatus.FAILED, null, plan.shellCommand(), srt,
                        "FFmpeg 导出返回非零状态（" + process.exitValue() + "）：" + truncate(outputLog.toString(), 400));
            }
            GeneratedMediaReference ref = mediaStorageService.prepareGenerated(
                    "timeline-" + timeline.getId(), System.currentTimeMillis(), GeneratedMediaFormat.MP4);
            mediaStorageService.storeGeneratedFile(outputMp4, Files.size(outputMp4), ref);
            log.info("Timeline FFmpeg export succeeded timelineId={} url={} bytes={}",
                    timeline.getId(), ref.url(), Files.size(outputMp4));
            return new TimelineExportResult(TimelineExportStatus.READY, ref.url(), plan.shellCommand(), srt, null);
        } catch (Exception exception) {
            log.warn("Timeline FFmpeg export failed timelineId={} cause={}", timeline.getId(), exception.getMessage());
            return new TimelineExportResult(TimelineExportStatus.FAILED, null, plan.shellCommand(), srt,
                    "FFmpeg 导出异常：" + exception.getMessage());
        } finally {
            if (workDir != null) {
                cleanupDirectory(workDir);
            }
        }
    }

    /** 编译确定性 FFmpeg 参数数组与可读命令文本（同时支持服务端直接执行与人工下载复现）。 */
    public CompiledFfmpegPlan compilePlan(
            Timeline timeline,
            List<TimelineTrack> tracks,
            List<TimelineClip> clips,
            TimelineMixConfig cfg,
            String srtContent,
            String subtitleFileExpr,
            String outputFilePath) {
        int fps = Objects.requireNonNullElse(timeline.getFps(), 24);
        int width = Objects.requireNonNullElse(timeline.getWidth(), 1920);
        int height = Objects.requireNonNullElse(timeline.getHeight(), 1080);

        Map<Long, TimelineTrack> trackMap = new LinkedHashMap<>();
        for (TimelineTrack track : tracks) {
            trackMap.put(track.getId(), track);
        }

        List<TimelineClip> videoClips = new ArrayList<>();
        List<AudioClipBinding> dialogueClips = new ArrayList<>();
        List<AudioClipBinding> sfxClips = new ArrayList<>();
        List<AudioClipBinding> bgmClips = new ArrayList<>();
        boolean bgmDucking = false;

        for (TimelineClip clip : clips) {
            TimelineTrack track = trackMap.get(clip.getTrackId());
            if (track == null || Boolean.TRUE.equals(track.getMuted()) || !StringUtils.hasText(clip.getMediaUrl())) {
                continue;
            }
            if (track.getTrackType() == TimelineTrackType.VIDEO) {
                videoClips.add(clip);
            } else if (track.getTrackType() == TimelineTrackType.DIALOGUE) {
                dialogueClips.add(new AudioClipBinding(track, clip));
            } else if (track.getTrackType() == TimelineTrackType.SFX) {
                sfxClips.add(new AudioClipBinding(track, clip));
            } else if (track.getTrackType() == TimelineTrackType.BGM) {
                bgmClips.add(new AudioClipBinding(track, clip));
                if (Boolean.TRUE.equals(track.getDuckingEnabled())) {
                    bgmDucking = true;
                }
            }
        }
        videoClips.sort(Comparator.comparingInt(c -> Objects.requireNonNullElse(c.getTimelineStartMs(), 0)));

        List<String> args = new ArrayList<>();
        args.add("ffmpeg");
        args.add("-y");

        List<String> filterParts = new ArrayList<>();
        int inputIdx = 0;
        boolean allLocal = true;

        // 1. 视频主轨裁切、分辨率归一与无缝拼接
        List<String> vLabels = new ArrayList<>();
        for (int i = 0; i < videoClips.size(); i++) {
            TimelineClip clip = videoClips.get(i);
            ResolvedInput resolved = resolveInputPath(clip.getMediaUrl());
            allLocal = allLocal && resolved.local();
            args.add("-i");
            args.add(resolved.path());

            double trimStartSec = Objects.requireNonNullElse(clip.getSourceTrimStartMs(), 0) / 1000.0;
            int clipDurationMs = Math.max(200,
                    Objects.requireNonNullElse(clip.getTimelineEndMs(), 3000)
                            - Objects.requireNonNullElse(clip.getTimelineStartMs(), 0));
            double trimEndSec = clip.getSourceTrimEndMs() != null && clip.getSourceTrimEndMs() > Objects.requireNonNullElse(clip.getSourceTrimStartMs(), 0)
                    ? clip.getSourceTrimEndMs() / 1000.0
                    : trimStartSec + (clipDurationMs / 1000.0);

            String label = "[v" + i + "]";
            filterParts.add(String.format(Locale.ROOT,
                    "[%d:v]trim=start=%.3f:end=%.3f,setpts=PTS-STARTPTS,scale=%d:%d:force_original_aspect_ratio=decrease,"
                            + "pad=%d:%d:(ow-iw)/2:(oh-ih)/2,fps=%d,format=yuv420p%s",
                    inputIdx, trimStartSec, trimEndSec, width, height, width, height, fps, label));
            vLabels.add(label);
            inputIdx++;
        }

        String finalVideoLabel = "[vout]";
        if (!vLabels.isEmpty()) {
            String baseVideoLabel = (Boolean.TRUE.equals(cfg.burnSubtitles()) && StringUtils.hasText(srtContent))
                    ? "[vbase]" : finalVideoLabel;
            filterParts.add(String.join("", vLabels) + "concat=n=" + vLabels.size() + ":v=1:a=0" + baseVideoLabel);
            if (!baseVideoLabel.equals(finalVideoLabel)) {
                filterParts.add(baseVideoLabel + "subtitles='" + subtitleFileExpr + "'" + finalVideoLabel);
            }
        }

        // 2. 对白轨（J/L-Cut adelay + EBU R128 归一化）
        String dialogueStem = null;
        if (!dialogueClips.isEmpty()) {
            List<String> dLabels = new ArrayList<>();
            for (int i = 0; i < dialogueClips.size(); i++) {
                AudioClipBinding b = dialogueClips.get(i);
                ResolvedInput resolved = resolveInputPath(b.clip().getMediaUrl());
                allLocal = allLocal && resolved.local();
                args.add("-i");
                args.add(resolved.path());
                String lbl = "[dlg" + i + "]";
                filterParts.add(buildAudioClipFilter(inputIdx++, b.track(), b.clip(), lbl));
                dLabels.add(lbl);
            }
            if (dLabels.size() == 1) {
                filterParts.add(String.format(Locale.ROOT,
                        "%sloudnorm=I=%.1f:TP=%.1f:LRA=%.1f[dlg_norm]",
                        dLabels.getFirst(), cfg.targetLufs(), cfg.truePeakDb(), cfg.loudnessRange()));
            } else {
                filterParts.add(String.format(Locale.ROOT,
                        "%samix=inputs=%d:normalize=0,loudnorm=I=%.1f:TP=%.1f:LRA=%.1f[dlg_norm]",
                        String.join("", dLabels), dLabels.size(), cfg.targetLufs(), cfg.truePeakDb(), cfg.loudnessRange()));
            }
            dialogueStem = "[dlg_norm]";
        }

        // 3. 音效轨（SFX adelay + 增益）
        String sfxStem = null;
        if (!sfxClips.isEmpty()) {
            List<String> sLabels = new ArrayList<>();
            for (int i = 0; i < sfxClips.size(); i++) {
                AudioClipBinding b = sfxClips.get(i);
                ResolvedInput resolved = resolveInputPath(b.clip().getMediaUrl());
                allLocal = allLocal && resolved.local();
                args.add("-i");
                args.add(resolved.path());
                String lbl = "[sfx" + i + "]";
                filterParts.add(buildAudioClipFilter(inputIdx++, b.track(), b.clip(), lbl));
                sLabels.add(lbl);
            }
            if (sLabels.size() == 1) {
                sfxStem = sLabels.getFirst();
            } else {
                filterParts.add(String.join("", sLabels) + "amix=inputs=" + sLabels.size() + ":normalize=0[sfx_mix]");
                sfxStem = "[sfx_mix]";
            }
        }

        // 4. 背景音乐轨（支持对白触发 sidechaincompress 自动闪避）
        String bgmStem = null;
        if (!bgmClips.isEmpty()) {
            List<String> bLabels = new ArrayList<>();
            for (int i = 0; i < bgmClips.size(); i++) {
                AudioClipBinding b = bgmClips.get(i);
                ResolvedInput resolved = resolveInputPath(b.clip().getMediaUrl());
                allLocal = allLocal && resolved.local();
                args.add("-i");
                args.add(resolved.path());
                String lbl = "[bgm" + i + "]";
                filterParts.add(buildAudioClipFilter(inputIdx++, b.track(), b.clip(), lbl));
                bLabels.add(lbl);
            }
            String bgmRaw;
            if (bLabels.size() == 1) {
                bgmRaw = bLabels.getFirst();
            } else {
                filterParts.add(String.join("", bLabels) + "amix=inputs=" + bLabels.size() + ":normalize=0[bgm_mix]");
                bgmRaw = "[bgm_mix]";
            }
            if (bgmDucking && dialogueStem != null) {
                // 对白作为 sidechain 侧链触发器自动压低 BGM（避免台词被配乐盖住）
                filterParts.add(dialogueStem + "asplit=2[dlg_main][dlg_sc]");
                dialogueStem = "[dlg_main]";
                filterParts.add(String.format(Locale.ROOT,
                        "%s[dlg_sc]sidechaincompress=threshold=0.05:ratio=6:attack=30:release=400,volume=%.1fdB[bgm_ducked]",
                        bgmRaw, cfg.bgmDuckingDb()));
                bgmStem = "[bgm_ducked]";
            } else {
                bgmStem = bgmRaw;
            }
        }

        // 5. 最终音频总轨混音 + EBU R128 母带响度归一
        List<String> finalAudioInputs = new ArrayList<>();
        if (dialogueStem != null) finalAudioInputs.add(dialogueStem);
        if (sfxStem != null) finalAudioInputs.add(sfxStem);
        if (bgmStem != null) finalAudioInputs.add(bgmStem);

        boolean hasAudio = !finalAudioInputs.isEmpty();
        if (hasAudio) {
            if (finalAudioInputs.size() == 1) {
                filterParts.add(String.format(Locale.ROOT,
                        "%sloudnorm=I=%.1f:TP=%.1f:LRA=%.1f[aout]",
                        finalAudioInputs.getFirst(), cfg.targetLufs(), cfg.truePeakDb(), cfg.loudnessRange()));
            } else {
                filterParts.add(String.format(Locale.ROOT,
                        "%samix=inputs=%d:duration=longest:normalize=0,loudnorm=I=%.1f:TP=%.1f:LRA=%.1f[aout]",
                        String.join("", finalAudioInputs), finalAudioInputs.size(),
                        cfg.targetLufs(), cfg.truePeakDb(), cfg.loudnessRange()));
            }
        }

        String filterComplex = String.join(";\n", filterParts);
        if (!filterParts.isEmpty()) {
            args.add("-filter_complex");
            args.add(String.join(";", filterParts));
        }
        if (!vLabels.isEmpty()) {
            args.add("-map");
            args.add(finalVideoLabel);
        }
        if (hasAudio) {
            args.add("-map");
            args.add("[aout]");
        }
        args.add("-c:v");
        args.add("libx264");
        args.add("-crf");
        args.add(String.valueOf(cfg.videoCrf()));
        args.add("-pix_fmt");
        args.add("yuv420p");
        if (hasAudio) {
            args.add("-c:a");
            args.add("aac");
            args.add("-b:a");
            args.add(cfg.audioBitrateKbps() + "k");
        }
        args.add("-movflags");
        args.add("+faststart");
        args.add(outputFilePath);

        return new CompiledFfmpegPlan(args, renderShellCommand(args), filterComplex, vLabels.size(), allLocal);
    }

    /** 为单条音频片段构建裁切、淡入淡出、轨+片段组合增益及时间线入点延迟链（支持 J/L-Cut）。 */
    private static String buildAudioClipFilter(int inputIdx, TimelineTrack track, TimelineClip clip, String outLabel) {
        double trimStartSec = Objects.requireNonNullElse(clip.getSourceTrimStartMs(), 0) / 1000.0;
        double trackDb = track.getVolumeDb() == null ? 0.0 : track.getVolumeDb().doubleValue();
        double clipDb = clip.getGainDb() == null ? 0.0 : clip.getGainDb().doubleValue();
        double totalDb = trackDb + clipDb;
        int delayMs = Math.max(0, Objects.requireNonNullElse(clip.getTimelineStartMs(), 0));
        int fadeInMs = Math.max(0, Objects.requireNonNullElse(clip.getFadeInMs(), 0));
        int fadeOutMs = Math.max(0, Objects.requireNonNullElse(clip.getFadeOutMs(), 0));

        StringBuilder chain = new StringBuilder();
        chain.append('[').append(inputIdx).append(":a]");
        if (clip.getSourceTrimEndMs() != null && clip.getSourceTrimEndMs() > Objects.requireNonNullElse(clip.getSourceTrimStartMs(), 0)) {
            chain.append(String.format(Locale.ROOT, "atrim=start=%.3f:end=%.3f,asetpts=PTS-STARTPTS",
                    trimStartSec, clip.getSourceTrimEndMs() / 1000.0));
        } else if (trimStartSec > 0) {
            chain.append(String.format(Locale.ROOT, "atrim=start=%.3f,asetpts=PTS-STARTPTS", trimStartSec));
        } else {
            chain.append("asetpts=PTS-STARTPTS");
        }
        if (fadeInMs > 0) {
            chain.append(String.format(Locale.ROOT, ",afade=t=in:st=0:d=%.3f", fadeInMs / 1000.0));
        }
        if (fadeOutMs > 0) {
            int durMs = Math.max(fadeOutMs, Objects.requireNonNullElse(clip.getTimelineEndMs(), delayMs + 2000) - delayMs);
            double outStart = Math.max(0, (durMs - fadeOutMs) / 1000.0);
            chain.append(String.format(Locale.ROOT, ",afade=t=out:st=%.3f:d=%.3f", outStart, fadeOutMs / 1000.0));
        }
        if (Math.abs(totalDb) >= 0.05) {
            chain.append(String.format(Locale.ROOT, ",volume=%.1fdB", totalDb));
        }
        if (delayMs > 0) {
            chain.append(",adelay=").append(delayMs).append('|').append(delayMs);
        }
        chain.append(outLabel);
        return chain.toString();
    }

    private ResolvedInput resolveInputPath(String mediaUrl) {
        String normalized = mediaStorageService.normalizeStoredMediaReference(mediaUrl);
        if (StringUtils.hasText(normalized) && mediaStorageService.isLocalUploadPath(normalized)) {
            Optional<Path> localFile = localStorageStrategy.resolveLocalMediaPath(normalized);
            if (localFile.isPresent()) {
                return new ResolvedInput(localFile.get().toAbsolutePath().toString(), true);
            }
        }
        return new ResolvedInput(mediaUrl.strip(), false);
    }

    private static String formatSrtTimestamp(int totalMs) {
        int hours = totalMs / 3_600_000;
        int minutes = (totalMs % 3_600_000) / 60_000;
        int seconds = (totalMs % 60_000) / 1000;
        int millis = totalMs % 1000;
        return String.format(Locale.ROOT, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis);
    }

    private static String escapeFfmpegFilterPath(String rawPath) {
        return rawPath.replace("\\", "/").replace(":", "\\:").replace("'", "\\'");
    }

    private static String renderShellCommand(List<String> args) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < args.size(); i++) {
            if (i > 0) sb.append(' ');
            String token = args.get(i);
            if (token.contains(" ") || token.contains(";") || token.contains("[") || token.contains("'")) {
                sb.append('"').append(token.replace("\"", "\\\"")).append('"');
            } else {
                sb.append(token);
            }
        }
        return sb.toString();
    }

    private static String truncate(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) return text;
        return text.substring(0, maxLen) + "...";
    }

    private static void cleanupDirectory(Path dir) {
        try (var stream = Files.walk(dir)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (Exception ignored) {
                }
            });
        } catch (Exception ignored) {
        }
    }

    private record AudioClipBinding(TimelineTrack track, TimelineClip clip) {
    }

    private record ResolvedInput(String path, boolean local) {
    }

    /** 编译后的 FFmpeg 命令行与滤镜图元数据。 */
    public record CompiledFfmpegPlan(
            List<String> commandArgs,
            String shellCommand,
            String filterComplex,
            int videoInputCount,
            boolean allInputsLocallyResolved
    ) {
    }

    /** 时间线导出执行结果。 */
    public record TimelineExportResult(
            TimelineExportStatus status,
            String exportedMediaUrl,
            String exportScript,
            String srtContent,
            String diagnosticMessage
    ) {
    }
}
