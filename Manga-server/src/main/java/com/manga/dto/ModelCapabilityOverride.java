package com.manga.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 配置级能力声明，图片分别约束纯文字与参考图模式的原生尺寸。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ModelCapabilityOverride(
        List<String> resolutions,
        Integer maxReferenceImages,
        List<String> referenceSizes
) {
}
