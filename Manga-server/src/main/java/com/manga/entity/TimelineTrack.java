package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.manga.common.enums.TimelineTrackType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 多轨时间线轨道实体：支持 VIDEO / DIALOGUE / SFX / BGM / SUBTITLE 五类轨道与独立增益、静音、自动闪避控制。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("manga_timeline_track")
public class TimelineTrack {

    /** 轨道主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属项目主键。 */
    private Long projectId;
    /** 所属时间线主键。 */
    private Long timelineId;
    /** 轨道类型。 */
    private TimelineTrackType trackType;
    /** 轨道展示名。 */
    private String name;
    /** 轨道排序号。 */
    private Integer sortOrder;
    /** 轨道音量增益（dB）。 */
    private BigDecimal volumeDb;
    /** 是否静音。 */
    private Boolean muted;
    /** 是否启用对白触发自动闪避（BGM 轨使用）。 */
    private Boolean duckingEnabled;
    /** 创建时间。 */
    private LocalDateTime createdAt;
    /** 更新时间。 */
    private LocalDateTime updatedAt;
}
