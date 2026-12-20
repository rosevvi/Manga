package com.manga.agent.generation;

import com.manga.common.exception.BusinessException;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** 镜头与资产图片可选像素尺寸及各供应商原生画幅映射。 */
enum ImageGenerationSize {
    SQUARE(1024, 1024, "1:1", "1:1"),
    LANDSCAPE(1536, 1024, null, "3:2"),
    PORTRAIT(1024, 1536, null, "2:3"),
    AGNES_LANDSCAPE(1248, 832, "3:2", null),
    AGNES_PORTRAIT(832, 1248, "2:3", null),
    APIMART_WIDESCREEN(1920, 1080, null, "16:9"),
    APIMART_VERTICAL(1080, 1920, null, "9:16"),
    APIMART_LANDSCAPE_4_3(1440, 1080, null, "4:3"),
    APIMART_PORTRAIT_3_4(1080, 1440, null, "3:4");

    private final int width;
    private final int height;
    private final String agnesRatio;
    private final String apiMartRatio;

    ImageGenerationSize(int width, int height, String agnesRatio, String apiMartRatio) {
        this.width = width;
        this.height = height;
        this.agnesRatio = agnesRatio;
        this.apiMartRatio = apiMartRatio;
    }

    /** 返回生成表单可选择的实际产物尺寸。 */
    static List<String> options(GenerationProviderKey provider) {
        return Arrays.stream(values()).filter(size -> size.supports(provider))
                .map(size -> size.width + "x" + size.height).toList();
    }

    /** 匹配指定供应商支持的像素尺寸。 */
    static ImageGenerationSize require(GenerationProviderKey provider, int width, int height) {
        return Arrays.stream(values()).filter(size -> size.width == width && size.height == height && size.supports(provider))
                .findFirst().orElseThrow(() -> new BusinessException(GenerationError.INVALID));
    }

    /** 返回 Agnes 档位请求所用画幅。 */
    String agnesRatio() { return agnesRatio; }

    /** 返回 APIMart 图片生成请求所用画幅比例。 */
    String apiMartRatio() { return apiMartRatio; }

    /** 判断指定供应商是否开放该尺寸选项。 */
    private boolean supports(GenerationProviderKey provider) {
        if (provider == GenerationProviderKey.AGNES) {
            return Objects.nonNull(agnesRatio);
        }
        if (provider == GenerationProviderKey.APIMART) {
            return Objects.nonNull(apiMartRatio);
        }
        return this == SQUARE || this == LANDSCAPE || this == PORTRAIT;
    }
}
