package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.manga.common.enums.MotionDifficulty;
import com.manga.common.enums.NarrativeRealityMode;
import com.manga.common.enums.ShotDriveMode;
import com.manga.common.enums.StoryboardShotStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** 表示项目时间线中的单个分镜镜头（支持导演场次、跨镜人物状态与多版本首尾帧/候选视频）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("manga_storyboard_shot")
public class StoryboardShot {

    /** 分镜镜头主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属项目主键。 */
    private Long projectId;
    /** 所属剧本章节主键，可为空以兼容旧项目级镜头。 */
    private Long chapterId;
    /** 所属导演场次主键（允许按场次组织与连续性校验）。 */
    private Long sceneId;
    /** 分镜排序值。 */
    private Integer sortOrder;
    /** 分镜镜头编号。 */
    private String shotNumber;
    /** 分镜标题（展示信息，修改不触发下游标脏）。 */
    private String title;
    /** 镜头叙事目的（观众这一镜应看懂什么）。 */
    private String purpose;
    /** 单镜叙事时空覆盖，为空时继承场次设置。 */
    private NarrativeRealityMode realityMode;
    /** 分镜场景名称。 */
    private String sceneName;
    /** 景别或镜头类型。 */
    private String shotType;
    /** 镜头运动方式。 */
    private String cameraMovement;
    /** 视频驱动模式（I2V/FLF2V/MOTION_REF/MULTI_REF/TEXT）。 */
    private ShotDriveMode driveMode;
    /** 动作复杂度分级（L1–L5）。 */
    private MotionDifficulty motionDifficulty;
    /** 镜头时长，单位为秒。 */
    private Integer durationSeconds;
    /** 剪辑目标采用时长（毫秒）。 */
    private Integer editDurationMs;
    /** 供应商实际生成时长（毫秒）。 */
    private Integer generationDurationMs;
    /** 分镜画面内容。 */
    private String content;
    /** 起点静态状态（留足动作余量）。 */
    private String startState;
    /** 本镜唯一核心动作或情绪变化。 */
    private String coreChange;
    /** 终点静态状态。 */
    private String endState;
    /** 跨镜人物状态与摄影触发契约 JSON（姿态/朝向/持物手/道具/造型版本/触发器/必露元素/禁令）。 */
    private String continuityStateJson;
    /** 分镜对白。 */
    private String dialogue;
    /** 分镜音效说明。 */
    private String soundEffect;
    /** 分镜参考图片地址。 */
    private String imageUrl;
    /** 当前采用的生成产物，手动改换图片时解除关联。 */
    private Long imageArtifactId;
    /** 当前采用的首帧记录主键。 */
    private Long adoptedFirstFrameId;
    /** 当前采用的尾帧记录主键。 */
    private Long adoptedLastFrameId;
    /** 当前采用的候选视频记录主键。 */
    private Long adoptedTakeId;
    /** 分镜制作备注。 */
    private String notes;
    /** 自定义视频提示词，null 表示沿用镜头画面内容或标题。 */
    private String videoPrompt;
    /** 自定义视频提示词对应的中文译文，用于页面双语预览与编辑。 */
    private String videoPromptZh;
    /** 分镜镜头状态。 */
    private StoryboardShotStatus status;
    /** 实质视觉语义版本号（无关展示字段修改不递增）。 */
    private Integer contentVersion;
    /** 实质语义字段 SHA-256 指纹。 */
    private String semanticHash;
    /** 创建时间。 */
    private LocalDateTime createdAt;
    /** 最后更新时间。 */
    private LocalDateTime updatedAt;
    /** 创建人标识。 */
    private String createdBy;
    /** 最后更新人标识。 */
    private String updatedBy;
}
