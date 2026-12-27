package com.manga.agent.generation;

import com.manga.dto.ModelCapabilityOverride;
import com.manga.dto.ProjectAssetContracts;

import java.util.List;

/** 生成入口需要的最小配置摘要，不返回 API Key 或代理密码。 */
public record ImageGenerationOption(
        /** 供应商路由。 */ GenerationProviderKey provider,
        /** 配置主键，Fake 为空。 */ Long configId,
        /** 配置展示名称。 */ String name,
        /** 允许模型。 */ String model,
        /** 图片原生尺寸。 */ List<String> sizes,
        /** 当前端点支持接收参考图。 */ boolean supportsReferences,
        int maxReferenceImages,
        List<String> referenceSizes
) {
    static ImageGenerationOption image(GenerationProviderKey provider, Long id, String name, String model,
                                       boolean acceptsImages, ModelCapabilityOverride override) {
        var nativeSizes = ImageGenerationSize.options(provider);
        var text = restrict(nativeSizes, override == null ? null : override.resolutions());
        var images = restrict(nativeSizes, override == null ? null : override.referenceSizes());
        int limit = acceptsImages && !images.isEmpty() ? ProjectAssetContracts.MAX_REFERENCES : 0;
        if (override != null && override.maxReferenceImages() != null) {
            limit = Math.clamp(override.maxReferenceImages(), 0, limit);
        }
        return new ImageGenerationOption(provider, id, name, model, text, limit > 0, limit,
                limit == 0 ? List.of() : images);
    }

    private static List<String> restrict(List<String> nativeSizes, List<String> selected) {
        return selected == null || selected.isEmpty() ? nativeSizes : nativeSizes.stream().filter(selected::contains).toList();
    }
}
