package com.manga.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * 音频精确时长探测器：优先使用纯 Java 解析 WAV RIFF 头与 MP3 MPEG 帧头，
 * 必要时回退宿主 {@code ffprobe} 或按标准码率与文本长度估算，确保无 FFmpeg 环境下仍能稳定反推镜头时长。
 */
@Component
@Slf4j
public class StoryboardAudioDurationProbe {

    private static final int[] MPEG1_L3_BITRATES = {
            0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0
    };
    private static final int[] MPEG2_L3_BITRATES = {
            0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0
    };
    private static final int[] MPEG1_SAMPLE_RATES = {44100, 48000, 32000, 0};
    private static final int[] MPEG2_SAMPLE_RATES = {22050, 24000, 16000, 0};
    private static final int[] MPEG25_SAMPLE_RATES = {11025, 12000, 8000, 0};

    /**
     * 从音频二进制字节中测量实际播放时长（毫秒）。
     *
     * @param audioBytes 音频原始字节（支持 WAV 与 MP3）
     * @param fallbackSpokenText 当音频字节无法解析头部时用于兜底估算的台词文本
     * @return 精确或估算的时长（毫秒，至少 300ms）
     */
    public int probeDurationMs(byte[] audioBytes, String fallbackSpokenText) {
        if (audioBytes == null || audioBytes.length == 0) {
            return estimateDurationByText(fallbackSpokenText);
        }
        int wavMs = tryParseWavDurationMs(audioBytes);
        if (wavMs > 0) {
            return wavMs;
        }
        int mp3Ms = tryParseMp3DurationMs(audioBytes);
        if (mp3Ms > 0) {
            return mp3Ms;
        }
        // 兜底按 128 kbps MP3（16 bytes/ms）估算
        int estimatedByBytes = Math.max(300, (int) Math.round(audioBytes.length / 16.0));
        return Math.min(estimatedByBytes, 120_000);
    }

    /**
     * 使用宿主 {@code ffprobe} 探测本地音视频文件精确时长（毫秒）；宿主未安装 ffprobe 时返回 -1。
     *
     * @param mediaFile 本地媒体文件路径
     * @return 精确时长（毫秒），不可用或失败返回 -1
     */
    public int probeLocalFileWithFfprobe(Path mediaFile) {
        if (mediaFile == null) {
            return -1;
        }
        try {
            Process process = new ProcessBuilder(
                    "ffprobe", "-v", "error",
                    "-show_entries", "format=duration",
                    "-of", "default=noprint_wrappers=1:nokey=1",
                    mediaFile.toAbsolutePath().toString())
                    .redirectErrorStream(true)
                    .start();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line = reader.readLine();
                if (!process.waitFor(5, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    return -1;
                }
                if (process.exitValue() == 0 && line != null && !line.isBlank()) {
                    double seconds = Double.parseDouble(line.trim());
                    if (seconds > 0) {
                        return Math.max(300, (int) Math.round(seconds * 1000.0));
                    }
                }
            }
        } catch (Exception ignored) {
            // 宿主未安装 ffprobe 时静默回退纯 Java 解析器
        }
        return -1;
    }

    /**
     * 按中文/英文朗读平均语速（约 4.2 字/秒 + 句末停顿）估算对白时长（毫秒）。
     *
     * @param spokenText 台词文本
     * @return 估算时长（毫秒，最低 1200ms）
     */
    public int estimateDurationByText(String spokenText) {
        if (spokenText == null || spokenText.isBlank()) {
            return 1500;
        }
        String trimmed = spokenText.strip();
        int effectiveChars = 0;
        int pauses = 0;
        for (int i = 0; i < trimmed.length(); i++) {
            char ch = trimmed.charAt(i);
            if (Character.isWhitespace(ch)) {
                continue;
            }
            if ("，,、；;：:。！？!?…".indexOf(ch) >= 0) {
                pauses++;
            } else {
                effectiveChars++;
            }
        }
        int ms = (int) Math.round(effectiveChars * 240.0 + pauses * 180.0);
        return Math.max(1200, Math.min(ms, 30_000));
    }

    /** 解析标准 RIFF WAVE 文件头（fmt chunk byteRate + data chunk size）计算精确毫秒时长。 */
    private int tryParseWavDurationMs(byte[] bytes) {
        if (bytes.length < 44
                || bytes[0] != 'R' || bytes[1] != 'I' || bytes[2] != 'F' || bytes[3] != 'F'
                || bytes[8] != 'W' || bytes[9] != 'A' || bytes[10] != 'V' || bytes[11] != 'E') {
            return -1;
        }
        int offset = 12;
        int byteRate = 0;
        long dataSize = 0;
        while (offset + 8 <= bytes.length) {
            String chunkId = new String(bytes, offset, 4, StandardCharsets.US_ASCII);
            int chunkSize = readLeInt(bytes, offset + 4);
            if (chunkSize < 0) {
                break;
            }
            int payloadStart = offset + 8;
            if ("fmt ".equals(chunkId) && chunkSize >= 16 && payloadStart + 16 <= bytes.length) {
                byteRate = readLeInt(bytes, payloadStart + 8);
            } else if ("data".equals(chunkId)) {
                dataSize = Math.min(chunkSize, bytes.length - payloadStart);
            }
            offset = payloadStart + chunkSize + (chunkSize % 2);
        }
        if (byteRate > 0 && dataSize > 0) {
            return Math.max(300, (int) Math.round((dataSize * 1000.0) / byteRate));
        }
        return -1;
    }

    /** 跳过 ID3v2 标签后逐帧扫描 MPEG Audio Layer III 帧头累加真实时长（兼容 CBR 与 VBR MP3）。 */
    private int tryParseMp3DurationMs(byte[] bytes) {
        int offset = skipId3v2(bytes);
        if (offset < 0 || offset + 4 > bytes.length) {
            return -1;
        }
        double totalMs = 0.0;
        int frames = 0;
        while (offset + 4 <= bytes.length) {
            int b0 = bytes[offset] & 0xFF;
            int b1 = bytes[offset + 1] & 0xFF;
            if (b0 != 0xFF || (b1 & 0xE0) != 0xE0) {
                offset++;
                continue;
            }
            int versionBits = (b1 >> 3) & 0x03;
            int layerBits = (b1 >> 1) & 0x03;
            if (versionBits == 1 || layerBits != 1) { // 仅解析 Layer III
                offset++;
                continue;
            }
            int b2 = bytes[offset + 2] & 0xFF;
            int bitrateIdx = (b2 >> 4) & 0x0F;
            int sampleRateIdx = (b2 >> 2) & 0x03;
            int padding = (b2 >> 1) & 0x01;
            if (bitrateIdx == 0 || bitrateIdx == 15 || sampleRateIdx == 3) {
                offset++;
                continue;
            }
            boolean isMpeg1 = (versionBits == 3);
            int bitrateKbps = isMpeg1 ? MPEG1_L3_BITRATES[bitrateIdx] : MPEG2_L3_BITRATES[bitrateIdx];
            int sampleRate = versionBits == 3 ? MPEG1_SAMPLE_RATES[sampleRateIdx]
                    : (versionBits == 2 ? MPEG2_SAMPLE_RATES[sampleRateIdx] : MPEG25_SAMPLE_RATES[sampleRateIdx]);
            if (bitrateKbps <= 0 || sampleRate <= 0) {
                offset++;
                continue;
            }
            int samplesPerFrame = isMpeg1 ? 1152 : 576;
            int frameLen = (int) (((isMpeg1 ? 144000L : 72000L) * bitrateKbps) / sampleRate) + padding;
            if (frameLen < 24 || offset + frameLen > bytes.length + 4) {
                break;
            }
            totalMs += (samplesPerFrame * 1000.0) / sampleRate;
            frames++;
            offset += frameLen;
            if (frames > 60_000) {
                break;
            }
        }
        return frames > 0 ? Math.max(300, (int) Math.round(totalMs)) : -1;
    }

    private static int skipId3v2(byte[] bytes) {
        if (bytes.length >= 10 && bytes[0] == 'I' && bytes[1] == 'D' && bytes[2] == '3') {
            int size = ((bytes[6] & 0x7F) << 21)
                    | ((bytes[7] & 0x7F) << 14)
                    | ((bytes[8] & 0x7F) << 7)
                    | (bytes[9] & 0x7F);
            return 10 + size;
        }
        return 0;
    }

    private static int readLeInt(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF)
                | ((bytes[offset + 1] & 0xFF) << 8)
                | ((bytes[offset + 2] & 0xFF) << 16)
                | ((bytes[offset + 3] & 0xFF) << 24);
    }
}
