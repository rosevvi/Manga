package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 导演场次独立对白时间线实体：归属导演场次，支持一句台词自然跨越多个镜头（J-Cut / L-Cut）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("manga_storyboard_dialogue")
public class StoryboardDialogue {

    /** 场次对白主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属项目主键。 */
    private Long projectId;
    /** 所属导演场次主键。 */
    private Long sceneId;
    /** 来源剧本对白主键（可选）。 */
    private Long scriptDialogueId;
    /** 说话角色资产主键，旁白可为空。 */
    private Long speakerAssetId;
    /** 说话人展示名或“旁白”。 */
    private String speakerName;
    /** 对白类型：DIALOGUE / VOICEOVER / INNER_MONOLOGUE。 */
    private String dialogueType;
    /** 原台词或旁白文本。 */
    private String spokenText;
    /** 语气与表演副文本。 */
    private String deliveryTone;
    /** 场次时间线起始偏移（毫秒）。 */
    private Integer startOffsetMs;
    /** 场次时间线结束偏移（毫秒）。 */
    private Integer endOffsetMs;
    /** 场次内对白顺序。 */
    private Integer sortOrder;
    /** 实质语义版本号（台词文本、说话人或语气变更时递增）。 */
    private Integer contentVersion;
    /** 创建时间。 */
    private LocalDateTime createdAt;
    /** 更新时间。 */
    private LocalDateTime updatedAt;
    /** 创建操作者。 */
    private String createdBy;
    /** 最后更新操作者。 */
    private String updatedBy;
}
