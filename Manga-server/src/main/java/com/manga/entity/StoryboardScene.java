package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.manga.common.enums.NarrativeRealityMode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 分镜导演场次实体：归属项目与章节，可由单段剧本场景拆分为多个导演场次，承载场次导演卡与连续性圣经。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("manga_storyboard_scene")
public class StoryboardScene {

    /** 导演场次主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属项目主键。 */
    private Long projectId;
    /** 所属章节主键。 */
    private Long chapterId;
    /** 来源剧本场景主键，允许一段剧本场景拆成多个导演场次。 */
    private Long scriptSceneId;
    /** 关联项目场景资产主键。 */
    private Long sceneAssetId;
    /** 场次排序序号。 */
    private Integer sortOrder;
    /** 场次编号（如 SCENE-001）。 */
    private String sceneCode;
    /** 展示标题（修改不触发下游标脏）。 */
    private String title;
    /** 叙事时空模式。 */
    private NarrativeRealityMode realityMode;
    /** 本场核心冲突。 */
    private String coreConflict;
    /** 叙事视角与空间基调。 */
    private String perspective;
    /** 整场情绪推进弧线。 */
    private String emotionalArc;
    /** 时间、天气与主光源方向。 */
    private String lightingDirection;
    /** 180 度空间轴线及角色相对位置与高度关系。 */
    private String spatialAxis;
    /** 导演卡扩展 JSON（观众注意点、排除项、角色初始状态、允许改编范围）。 */
    private String directingNotesJson;
    /** 实质视觉语义版本号（仅实质语义变更递增）。 */
    private Integer contentVersion;
    /** 实质视觉语义 SHA-256 指纹。 */
    private String semanticHash;
    /** 创建时间。 */
    private LocalDateTime createdAt;
    /** 更新时间。 */
    private LocalDateTime updatedAt;
    /** 创建操作者。 */
    private String createdBy;
    /** 最后更新操作者。 */
    private String updatedBy;
}
