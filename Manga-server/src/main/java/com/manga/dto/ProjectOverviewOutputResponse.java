package com.manga.dto;

import com.manga.common.enums.ProjectAssetKind;
import lombok.Builder;

import java.time.LocalDateTime;

/** 精简的最近生成作品画廊条目，携带业务对象标题与跳转坐标。 */
@Builder
public record ProjectOverviewOutputResponse(
        /** 生成作业标识。 */
        String jobId,
        /** 提交生成作业的创作运行标识。 */
        String runId,
        /** 画廊类型，用于区分分镜图片、分镜视频和资产图片。 */
        String outputKind,
        /** 画廊展示的分镜标题或资产名称。 */
        String title,
        /** 画廊副标题，可显示场景、章节或视觉项名称。 */
        String subtitle,
        /** 生成产物的预览地址。 */
        String previewUrl,
        /** 产物是否为视频。 */
        boolean video,
        /** 产物是否已被采用。 */
        boolean adopted,
        /** 分镜产物的跳转目标。 */
        Long shotId,
        /** 分镜所在章节，或资产首次关联的章节。 */
        Long chapterId,
        /** 资产产物的跳转目标。 */
        Long assetId,
        /** 关联项目资产的类别，分镜产物为空。 */
        ProjectAssetKind assetKind,
        /** 作业完成时间，尚未记录完成时间时使用作业创建时间。 */
        LocalDateTime createdAt
) {
}
