package com.manga.dto;

import com.manga.common.enums.StoryboardShotStatus;

import java.time.LocalDateTime;

/** 返回分镜镜头的完整创作信息。 */
public record StoryboardShotResponse(
        /** 分镜镜头主键。 */
        Long id,
        /** 所属项目主键。 */
        Long projectId,
        /** 所属章节主键。 */
        Long chapterId,
        /** 分镜排序值。 */
        int sortOrder,
        /** 分镜镜头编号。 */
        String shotNumber,
        /** 分镜标题。 */
        String title,
        /** 分镜场景名称。 */
        String sceneName,
        /** 景别或镜头类型。 */
        String shotType,
        /** 镜头运动方式。 */
        String cameraMovement,
        /** 镜头时长，单位为秒。 */
        int durationSeconds,
        /** 分镜画面内容。 */
        String content,
        /** 分镜对白。 */
        String dialogue,
        /** 分镜音效说明。 */
        String soundEffect,
        /** 分镜参考图片地址。 */
        String imageUrl,
        /** 分镜制作备注。 */
        String notes,
        /** 分镜镜头状态。 */
        StoryboardShotStatus status,
        /** 创建时间。 */
        LocalDateTime createdAt,
        /** 最后更新时间。 */
        LocalDateTime updatedAt,
        /** 分镜图片短期预览地址，编辑时使用稳定的 imageUrl。 */
        String imagePreviewUrl,
        /** 当前用户为此镜头生成的最近可预览视频。 */
        VideoPreview videoPreview,
        /** 自定义视频提示词，缺省时沿用镜头画面内容或标题。 */
        String videoPrompt,
        /** 自定义视频提示词对应的中文译文，用于页面双语预览与编辑。 */
        String videoPromptZh
) {
    /** 兼容未携带中文视频提示词译文的旧构造调用。 */
    public StoryboardShotResponse(
            Long id, Long projectId, Long chapterId, int sortOrder, String shotNumber, String title,
            String sceneName, String shotType, String cameraMovement, int durationSeconds,
            String content, String dialogue, String soundEffect, String imageUrl, String notes,
            StoryboardShotStatus status, LocalDateTime createdAt, LocalDateTime updatedAt,
            String imagePreviewUrl, VideoPreview videoPreview, String videoPrompt) {
        this(id, projectId, chapterId, sortOrder, shotNumber, title, sceneName, shotType, cameraMovement,
                durationSeconds, content, dialogue, soundEffect, imageUrl, notes, status, createdAt,
                updatedAt, imagePreviewUrl, videoPreview, videoPrompt, null);
    }

    /** 分镜工作台播放及下载所需的最小信息。 */
    public record VideoPreview(
            /** 用于重新申请附件下载地址。 */ String jobId,
            /** 平台本地地址或短期签名播放地址。 */ String url
    ) { }
}
