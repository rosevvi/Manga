package com.manga.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 用户在 AI 配置页为自定义视频模型或私有网关显式声明的能力目录覆盖项，
 * 避免对未知模型按硬编码名称前缀误判（支持首尾帧、原生音频、动作参考、合法时长与分辨率）。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record VideoCapabilityOverride(
        List<String> resolutions,
        Integer minSeconds,
        Integer maxSeconds,
        Integer maxReferenceImages,
        Boolean supportsSeed,
        Boolean supportsAudio,
        Boolean supportsLastFrame,
        Boolean supportsMotionRef,
        String preferredLanguage
) {
}
