package com.manga.agent.generation;

import com.manga.common.enums.AiProviderType;
import com.manga.common.exception.BusinessException;
import com.manga.dto.VideoCapabilityOverride;
import com.manga.integration.ai.MiniMaxEndpoint;

import java.util.List;
import java.util.Locale;

/** 分镜表单和审批共用输出限制。各分辨率列表首项为兼容已有作业的默认值。 */
public record VideoOutputOptions(
        List<String> resolutions,
        int minSeconds,
        int maxSeconds,
        int maxReferenceImages,
        boolean supportsSeed,
        boolean supportsAudio,
        List<String> promptExpansionModes
) {
    static final String H3_DEFAULT = "768P";
    private static final String SQUARE = "1K";
    private static final int MIN_SECONDS = 4;
    private static final int STANDARD_IMAGES = 8;
    private static final int FLASH_IMAGES = 5;
    static final int VECTRON_IMAGES = 9;
    private static final int MAX_SECONDS = 12;
    private static final int VECTRON_MAX_SECONDS = 15;
    private static final int MAX_MODEL_MIN_SECONDS = 5;

    static VideoOutputOptions forModel(AiProviderType provider, String model) {
        if (provider == AiProviderType.VECTRON_MINIMAX) {
            return new VideoOutputOptions(List.of(H3_DEFAULT, "480P"), MIN_SECONDS, VECTRON_MAX_SECONDS, VECTRON_IMAGES,
                    false, true, List.of());
        }
        if (provider == AiProviderType.MINIMAX) {
            boolean max = MiniMaxEndpoint.MAX_VIDEO_MODEL.equals(model);
            List<String> sizes = "MiniMax-H3".equals(model) ? List.of(H3_DEFAULT, "2K") : List.of(H3_DEFAULT, "480P");
            return new VideoOutputOptions(sizes, max ? MAX_MODEL_MIN_SECONDS : MIN_SECONDS, MAX_SECONDS,
                    STANDARD_IMAGES, false, true, max ? List.of("balanced", "quality", "disabled") : List.of());
        }
        if (provider == AiProviderType.APIMART) {
            return forApiMart(model);
        }
        List<String> sizes = AgnesVideoModel.STANDARD.id().equals(model)
                ? List.of(AgnesVideoModel.SIZE, "1080P", SQUARE, "2K") : List.of(AgnesVideoModel.SIZE);
        int imageLimit = AgnesVideoModel.FLASH.id().equals(model) ? FLASH_IMAGES : STANDARD_IMAGES;
        return new VideoOutputOptions(sizes, MIN_SECONDS, MAX_SECONDS, imageLimit,
                AgnesVideoModel.find(model).isPresent(), false, List.of());
    }

    /** 按 APIMart 视频模型家族返回分辨率、时长与参考图上限；未知模型回退为通用宽容档位以保持扩展性。 */
    private static VideoOutputOptions forApiMart(String model) {
        String lower = model == null ? "" : model.trim().toLowerCase(Locale.ROOT);
        if (lower.startsWith("minimax-h3")) {
            return new VideoOutputOptions(
                    List.of(H3_DEFAULT, "2K", "480P"),
                    ApiMartConstants.STANDARD_VIDEO_MIN_SECONDS,
                    ApiMartConstants.STANDARD_VIDEO_MAX_SECONDS,
                    ApiMartConstants.DEFAULT_VIDEO_MAX_REFERENCE_IMAGES,
                    false, true, List.of());
        }
        if (lower.startsWith("veo")) {
            return new VideoOutputOptions(
                    List.of(ApiMartConstants.DEFAULT_VIDEO_RESOLUTION, "1080P"),
                    ApiMartConstants.VEO_VIDEO_MIN_SECONDS,
                    ApiMartConstants.VEO_VIDEO_MAX_SECONDS,
                    ApiMartConstants.VEO_VIDEO_MAX_REFERENCE_IMAGES,
                    false, true, List.of());
        }
        if (lower.startsWith("seedance")) {
            return new VideoOutputOptions(
                    List.of(ApiMartConstants.DEFAULT_VIDEO_RESOLUTION, "1080P", "480P"),
                    ApiMartConstants.STANDARD_VIDEO_MIN_SECONDS,
                    ApiMartConstants.STANDARD_VIDEO_MAX_SECONDS,
                    ApiMartConstants.DEFAULT_VIDEO_MAX_REFERENCE_IMAGES,
                    true, true, List.of());
        }
        if (lower.startsWith("wan")) {
            return new VideoOutputOptions(
                    List.of("1080P", ApiMartConstants.DEFAULT_VIDEO_RESOLUTION, "480P"),
                    ApiMartConstants.DEFAULT_VIDEO_MIN_SECONDS,
                    ApiMartConstants.DEFAULT_VIDEO_MAX_SECONDS,
                    ApiMartConstants.DEFAULT_VIDEO_MAX_REFERENCE_IMAGES,
                    true, true, List.of());
        }
        if (lower.startsWith("vidu")) {
            return new VideoOutputOptions(
                    List.of(ApiMartConstants.DEFAULT_VIDEO_RESOLUTION, "1080P", "540P", "2K"),
                    ApiMartConstants.VIDU_VIDEO_MIN_SECONDS,
                    ApiMartConstants.VIDU_VIDEO_MAX_SECONDS,
                    ApiMartConstants.DEFAULT_VIDEO_MAX_REFERENCE_IMAGES,
                    false, true, List.of());
        }
        if (lower.startsWith("kling")) {
            return new VideoOutputOptions(
                    List.of("1080P", ApiMartConstants.DEFAULT_VIDEO_RESOLUTION, "480P"),
                    ApiMartConstants.KLING_VIDEO_MIN_SECONDS,
                    ApiMartConstants.KLING_VIDEO_MAX_SECONDS,
                    ApiMartConstants.DEFAULT_VIDEO_MAX_REFERENCE_IMAGES,
                    false, true, List.of());
        }
        return new VideoOutputOptions(
                List.of(ApiMartConstants.DEFAULT_VIDEO_RESOLUTION, "1080P", "480P", "2K"),
                ApiMartConstants.DEFAULT_VIDEO_MIN_SECONDS,
                ApiMartConstants.DEFAULT_VIDEO_MAX_SECONDS,
                ApiMartConstants.DEFAULT_VIDEO_MAX_REFERENCE_IMAGES,
                true, true, List.of());
    }

    /** 将用户显式声明的自定义视频能力覆盖叠加在内置能力之上，避免未知模型被前缀规则误拦。 */
    public VideoOutputOptions withOverride(VideoCapabilityOverride override) {
        if (override == null) {
            return this;
        }
        List<String> nextRes = override.resolutions() != null && !override.resolutions().isEmpty()
                ? override.resolutions() : resolutions;
        int nextMin = override.minSeconds() != null && override.minSeconds() > 0 ? override.minSeconds() : minSeconds;
        int nextMax = override.maxSeconds() != null && override.maxSeconds() >= nextMin ? override.maxSeconds() : maxSeconds;
        int nextMaxImages = override.maxReferenceImages() != null && override.maxReferenceImages() >= 0
                ? override.maxReferenceImages() : maxReferenceImages;
        boolean nextSeed = override.supportsSeed() != null ? override.supportsSeed() : supportsSeed;
        boolean nextAudio = override.supportsAudio() != null ? override.supportsAudio() : supportsAudio;
        return new VideoOutputOptions(nextRes, nextMin, nextMax, nextMaxImages, nextSeed, nextAudio, promptExpansionModes);
    }

    void validate(VideoGenerationChange change) {
        if (change.seconds() < minSeconds || change.seconds() > maxSeconds) throw new BusinessException(GenerationError.INVALID);
        VideoOutputSettings output = change.output();
        if (output == null) return;
        if (output.resolution() == null || !resolutions.contains(output.resolution())
                || (SQUARE.equals(output.resolution()) && !"1:1".equals(change.aspectRatio()))
                || (output.generateAudio() != null && !supportsAudio)
                || (output.seed() != null && (!supportsSeed || output.seed() < 0))
                || (output.promptExpansionMode() != null && !promptExpansionModes.contains(output.promptExpansionMode()))) {
            throw new BusinessException(GenerationError.INVALID);
        }
    }
}
