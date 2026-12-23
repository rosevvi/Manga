package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 多轨时间线素材片段实体：裁切区间随片段独立保存，支持 J/L-Cut 跨镜落点与独立音量淡入淡出。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("manga_timeline_clip")
public class TimelineClip {

    /** 片段主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属项目主键。 */
    private Long projectId;
    /** 所属时间线主键。 */
    private Long timelineId;
    /** 所属轨道主键。 */
    private Long trackId;
    /** 关联镜头主键（视频片段）。 */
    private Long shotId;
    /** 关联候选视频主键（保留各自剪辑裁切点）。 */
    private Long takeId;
    /** 关联独立对白主键（支持 J/L-Cut 跨镜）。 */
    private Long dialogueId;
    /** 复用的平台媒体产物主键。 */
    private Long artifactId;
    /** 片段媒体播放/渲染地址。 */
    private String mediaUrl;
    /** 时间线入点（毫秒）。 */
    private Integer timelineStartMs;
    /** 时间线出点（毫秒）。 */
    private Integer timelineEndMs;
    /** 源素材裁切入点（毫秒）。 */
    private Integer sourceTrimStartMs;
    /** 源素材裁切出点（毫秒，可为空表示到素材末尾）。 */
    private Integer sourceTrimEndMs;
    /** 片段音量微调（dB）。 */
    private BigDecimal gainDb;
    /** 淡入时长（毫秒）。 */
    private Integer fadeInMs;
    /** 淡出时长（毫秒）。 */
    private Integer fadeOutMs;
    /** 字幕文本或音效标签。 */
    private String textContent;
    /** 轨内排序号。 */
    private Integer sortOrder;
    /** 创建时间。 */
    private LocalDateTime createdAt;
    /** 更新时间。 */
    private LocalDateTime updatedAt;
}
