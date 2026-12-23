package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.manga.common.enums.TimelineExportStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 漫剧多轨精剪时间线主表实体，承载帧率、分辨率、混音配置（LUFS / BGM 闪避 / 字幕压制）及成片导出结果。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("manga_timeline")
public class Timeline {

    /** 时间线主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属项目主键。 */
    private Long projectId;
    /** 关联导演场次主键（整集时间线可为空）。 */
    private Long sceneId;
    /** 关联章节主键。 */
    private Long chapterId;
    /** 时间线标题。 */
    private String title;
    /** 导出帧率（默认 24）。 */
    private Integer fps;
    /** 导出画面宽度像素（默认 1920）。 */
    private Integer width;
    /** 导出画面高度像素（默认 1080）。 */
    private Integer height;
    /** 当前时间线总时长（毫秒）。 */
    private Integer totalDurationMs;
    /** 混音与字幕参数 JSON。 */
    private String mixConfigJson;
    /** 导出状态。 */
    private TimelineExportStatus exportStatus;
    /** 成片产物主键。 */
    private Long exportedArtifactId;
    /** 成片播放或下载地址。 */
    private String exportedMediaUrl;
    /** 生成的完整 FFmpeg filter_complex 导出命令与 SRT 字幕。 */
    private String exportScript;
    /** 导出失败原因或环境诊断说明。 */
    private String exportError;
    /** 创建时间。 */
    private LocalDateTime createdAt;
    /** 更新时间。 */
    private LocalDateTime updatedAt;
    /** 创建操作者。 */
    private String createdBy;
    /** 最后更新操作者。 */
    private String updatedBy;
}
