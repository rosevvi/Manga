package com.manga.agent.generation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

import static com.manga.common.constant.ValidationConstants.SHOT_VIDEO_PROMPT_MAX_LENGTH;

/** 冻结单镜头视频提案。模型和路由均由已保存的用户配置解析。 */
@JsonIgnoreProperties({"estimatedCost", "currency"})
public record VideoGenerationChange(
        /** 当前项目的目标镜头。 */ @NotNull @Positive Long shotId,
        /** 所选视频配置；为空则使用该用户的视频默认项。 */ @Positive Long configId,
        /** 视频画面与运动提示词。 */ @NotBlank @Size(max = SHOT_VIDEO_PROMPT_MAX_LENGTH) String prompt,
        /** 输出秒数。 */ @Min(4) @Max(15) int seconds,
        /** 输出宽高比。 */ @NotBlank String aspectRatio,
        /** 服务端冻结的模型。 */ String model,
        /** 冻结的无密钥连接配置。 */ GenerationConfigSnapshot configSnapshot,
        /** 视频生成模式；为空时按是否携带首尾帧或参考素材自动推导，兼容历史纯文本提案。 */ VideoGenerationMode mode,
        /** 首帧图引用（仅 KEYFRAME 模式）。 */ @Size(max = 2048) String firstFrameImage,
        /** 尾帧图引用（仅 KEYFRAME 模式）。 */ @Size(max = 2048) String lastFrameImage,
        /** 普通参考图引用列表（仅 REFERENCE 模式，具体上限由供应商决定）。 */ @Size(max = VideoOutputOptions.VECTRON_IMAGES) List<@NotBlank @Size(max = 2048) String> referenceImages,
        /** 参考音频引用列表（仅 REFERENCE 模式，上限 3 段）。 */ @Size(max = 3) List<@NotBlank @Size(max = 2048) String> referenceAudios,
        /** 旧提案不带此字段，按原供应商默认值执行。 */ @Valid VideoOutputSettings output
) {
    public VideoGenerationChange(Long shotId, Long configId, String prompt, int seconds, String aspectRatio,
            String model, GenerationConfigSnapshot configSnapshot, VideoGenerationMode mode, String firstFrameImage,
            String lastFrameImage, List<String> referenceImages, List<String> referenceAudios) {
        this(shotId, configId, prompt, seconds, aspectRatio, model, configSnapshot, mode, firstFrameImage,
                lastFrameImage, referenceImages, referenceAudios, null);
    }

    /** 兼容历史纯文生视频构造调用。 */
    public VideoGenerationChange(Long shotId, Long configId, String prompt, int seconds, String aspectRatio,
            String model, GenerationConfigSnapshot configSnapshot) {
        this(shotId, configId, prompt, seconds, aspectRatio, model, configSnapshot, null, null, null, null, null);
    }

    /** 解析实际生效的视频生成模式。 */
    public VideoGenerationMode resolvedMode() {
        if (mode != null) {
            return mode;
        }
        if (hasText(firstFrameImage) || hasText(lastFrameImage)) {
            return VideoGenerationMode.KEYFRAME;
        }
        if ((referenceImages != null && !referenceImages.isEmpty())
                || (referenceAudios != null && !referenceAudios.isEmpty())) {
            return VideoGenerationMode.REFERENCE;
        }
        return VideoGenerationMode.TEXT;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
