package com.manga.agent.generation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 将平台统一视频生成提案按 APIMart 模型家族协议组装为 {@code POST /v1/videos/generations} 请求体，
 * 完整支持文生视频、首尾帧、多图参考与参考音频。
 */
public final class ApiMartVideoPayloadBuilder {

    private ApiMartVideoPayloadBuilder() {
    }

    /** 构建 APIMart 视频提交请求体；空值字段自动省略，避免触发上游模式互斥校验。 */
    public static Map<String, Object> build(
            VideoGenerationChange input,
            String compiledPrompt,
            String firstFrameUrl,
            String lastFrameUrl,
            List<String> referenceImageUrls,
            List<String> referenceAudioUrls) {
        String model = input.model();
        String lowerModel = model == null ? "" : model.trim().toLowerCase(Locale.ROOT);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("prompt", compiledPrompt);
        body.put("duration", input.seconds());

        if (input.aspectRatio() != null && !input.aspectRatio().isBlank()) {
            String ratioKey = usesSizeForAspectRatio(lowerModel) ? "size" : "aspect_ratio";
            body.put(ratioKey, input.aspectRatio());
        }

        VideoOutputSettings output = input.output();
        if (output != null) {
            if (output.resolution() != null && !output.resolution().isBlank()) {
                body.put("resolution", formatResolution(lowerModel, output.resolution()));
            }
            if (output.seed() != null) {
                body.put("seed", output.seed());
            }
            applyAudioFlag(body, lowerModel, output.generateAudio());
        }

        VideoGenerationMode mode = input.resolvedMode();
        if (mode == VideoGenerationMode.KEYFRAME) {
            applyKeyframeImages(body, lowerModel, firstFrameUrl, lastFrameUrl);
        } else if (mode == VideoGenerationMode.REFERENCE) {
            applyReferenceMedia(body, lowerModel, referenceImageUrls, referenceAudioUrls);
        }
        return body;
    }

    /** 写入首尾帧参数：支持角色标注的模型使用 image_with_roles，其余兼容模型使用有序 image_urls。 */
    private static void applyKeyframeImages(
            Map<String, Object> body,
            String lowerModel,
            String firstFrameUrl,
            String lastFrameUrl) {
        if (supportsImageWithRoles(lowerModel)) {
            List<Map<String, String>> roles = new ArrayList<>(2);
            if (firstFrameUrl != null) {
                roles.add(Map.of("url", firstFrameUrl, "role", ApiMartConstants.ROLE_FIRST_FRAME));
            }
            if (lastFrameUrl != null) {
                roles.add(Map.of("url", lastFrameUrl, "role", ApiMartConstants.ROLE_LAST_FRAME));
            }
            if (!roles.isEmpty()) {
                body.put("image_with_roles", roles);
            }
            return;
        }
        List<String> ordered = new ArrayList<>(2);
        if (firstFrameUrl != null) {
            ordered.add(firstFrameUrl);
        }
        if (lastFrameUrl != null) {
            ordered.add(lastFrameUrl);
        }
        if (!ordered.isEmpty()) {
            body.put("image_urls", ordered);
        }
    }

    /** 写入参考素材参数：多模式模型通过 reference_image 角色显式进入参考生视频模式，避免被误判为首尾帧。 */
    private static void applyReferenceMedia(
            Map<String, Object> body,
            String lowerModel,
            List<String> referenceImageUrls,
            List<String> referenceAudioUrls) {
        if (referenceImageUrls != null && !referenceImageUrls.isEmpty()) {
            if (usesRoleForReferenceImages(lowerModel)) {
                List<Map<String, String>> roles = new ArrayList<>(referenceImageUrls.size());
                for (String url : referenceImageUrls) {
                    roles.add(Map.of("url", url, "role", ApiMartConstants.ROLE_REFERENCE_IMAGE));
                }
                body.put("image_with_roles", roles);
            } else {
                body.put("image_urls", referenceImageUrls);
            }
        }
        if (referenceAudioUrls != null && !referenceAudioUrls.isEmpty()) {
            body.put("audio_urls", referenceAudioUrls);
        }
    }

    /** 按模型家族写入音频开关字段，避免向未声明音频布尔参数的严格模型透传多余字段。 */
    private static void applyAudioFlag(Map<String, Object> body, String lowerModel, Boolean generateAudio) {
        if (generateAudio == null) {
            return;
        }
        if (lowerModel.startsWith("wan") || lowerModel.startsWith("vidu")) {
            body.put("audio", generateAudio);
        } else if (lowerModel.startsWith("seedance")) {
            body.put("generate_audio", generateAudio);
        } else if (!lowerModel.startsWith("minimax")
                && !lowerModel.startsWith("kling")
                && !lowerModel.startsWith("veo")
                && Boolean.FALSE.equals(generateAudio)) {
            body.put("generate_audio", false);
        }
    }

    /** 判断该模型是否通过 size 字段接收画幅比例（如 Seedance 系列）。 */
    private static boolean usesSizeForAspectRatio(String lowerModel) {
        return lowerModel.startsWith("seedance");
    }

    /** 判断该模型是否支持 APIMart 标准 image_with_roles 角色数组。 */
    private static boolean supportsImageWithRoles(String lowerModel) {
        return !lowerModel.startsWith("veo")
                && !lowerModel.startsWith("viduq3")
                && !lowerModel.startsWith("wan2.5")
                && !lowerModel.startsWith("wan2.6")
                && !lowerModel.startsWith("minimax-hailuo");
    }

    /** 判断该模型在参考生视频模式下应使用 image_with_roles 明确区分参考图与首尾帧。 */
    private static boolean usesRoleForReferenceImages(String lowerModel) {
        return lowerModel.startsWith("seedance")
                || lowerModel.startsWith("minimax-h3")
                || lowerModel.startsWith("wan3")
                || lowerModel.startsWith("viduq4");
    }

    /** 将分辨率档位规范为目标模型偏好的大小写格式（保留 2K/4K 大写，P 档按模型家族处理）。 */
    private static String formatResolution(String lowerModel, String resolution) {
        String trimmed = resolution.trim();
        if (trimmed.endsWith("K") || trimmed.endsWith("k")) {
            return trimmed.toUpperCase(Locale.ROOT);
        }
        boolean preferLowercaseP = lowerModel.startsWith("seedance")
                || lowerModel.startsWith("vidu")
                || lowerModel.startsWith("kling")
                || lowerModel.startsWith("veo")
                || lowerModel.startsWith("skyreels");
        return preferLowercaseP ? trimmed.toLowerCase(Locale.ROOT) : trimmed.toUpperCase(Locale.ROOT);
    }
}
