package com.manga.agent.prompt;

import lombok.Builder;

/**
 * 分镜上下文中相邻镜头（上一镜 / 下一镜）的轻量级连续性摘要，供视频与画面提示词衔接动作与机位。
 */
@Builder
public record PromptShotNeighborContext(
        /** 镜头编号（如 SHOT-001）。 */
        String shotNumber,
        /** 镜头标题。 */
        String title,
        /** 场景名称。 */
        String sceneName,
        /** 景别。 */
        String shotType,
        /** 运镜方式。 */
        String cameraMovement,
        /** 分镜标注时长（秒）。 */
        Integer durationSeconds,
        /** 画面内容摘要。 */
        String content,
        /** 对白摘要。 */
        String dialogue
) {
}
