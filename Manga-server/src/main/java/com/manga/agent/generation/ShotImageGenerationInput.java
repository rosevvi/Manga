package com.manga.agent.generation;

import com.manga.common.constant.ValidationConstants;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import static com.manga.common.constant.ValidationConstants.SHOT_IMAGE_PROMPT_MAX_LENGTH;

/** 页面为当前镜头选定的生图参数，镜头标识由创作任务目标提供。 */
public record ShotImageGenerationInput(
        /** 生图供应商。 */ @NotNull GenerationProviderKey provider,
        /** 用户选定的图片模型配置，流程验证模式可为空。 */ @Positive Long configId,
        /** 用户选定的模型编码。 */ @NotBlank @Size(max = ValidationConstants.AI_MODEL_MAX_LENGTH) String model,
        /** 实际发送给供应商的提示词。 */ @NotBlank @Size(max = SHOT_IMAGE_PROMPT_MAX_LENGTH) String prompt,
        /** 输出宽度，单位为像素。 */ @Min(512) @Max(2048) int width,
        /** 输出高度，单位为像素。 */ @Min(512) @Max(2048) int height
) { }
