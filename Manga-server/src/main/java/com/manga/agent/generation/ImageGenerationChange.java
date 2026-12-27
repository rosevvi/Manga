package com.manga.agent.generation;

import com.manga.common.constant.ValidationConstants;
import java.util.List;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import static com.manga.common.constant.ValidationConstants.GENERATION_PROMPT_MAX_LENGTH;

/** 图片生成提案，服务端冻结用户配置，审批后提交作业。 */
public record ImageGenerationChange(
    /** 供应商实现。 */ @NotNull GenerationProviderKey provider,
    /** 真实供应商使用的用户配置，流程验证时可为空。 */ @Positive Long configId,
    /** 当前配置中的模型编码。 */ @NotBlank @Size(max = ValidationConstants.AI_MODEL_MAX_LENGTH) String model,
    /** 图片提示词。 */ @NotBlank @Size(max = GENERATION_PROMPT_MAX_LENGTH) String prompt,
    /** 输出宽度像素。 */ @Min(512) @Max(2048) int width,
    /** 输出高度像素。 */ @Min(512) @Max(2048) int height,
    /** 服务端冻结的供应商端点和代理路由；模型传入值不会被信任。 */ GenerationConfigSnapshot configSnapshot,
    List<ImageReference> references
) {
    public ImageGenerationChange {
        references = references == null ? List.of() : List.copyOf(references);
    }

    public ImageGenerationChange(GenerationProviderKey provider, Long configId, String model,
                                 String prompt, int width, int height, GenerationConfigSnapshot snapshot) {
        this(provider, configId, model, prompt, width, height, snapshot, List.of());
    }
}
