-- ============================================================================
-- Manga 2.0 (P2 + P3): 角色多态衣橱标签、场景可站位槽位、质量门禁与 VLM 辅助校准
-- 兼容 MySQL 与 H2(MODE=MySQL)；保持表结构克制不冗余：复用 manga_project_asset 与
-- manga_asset_visual，新增单表 manga_storyboard_qc_review 统一承接人工质检与 VLM 辅助初筛。
-- ============================================================================

-- 1. 扩展资产视觉表：记录角色多态衣橱标签（常规 / 蒙面 / 战损 / 换装 / 神魂等）
ALTER TABLE manga_asset_visual
    ADD COLUMN variant_tag VARCHAR(64) NULL COMMENT '角色/道具状态变体标签，如 DEFAULT/MASKED/BATTLE_DAMAGED';

-- 2. 扩展项目资产表：记录场景资产的可站位槽位表（优先停留锚点，不锁死动态位移）
ALTER TABLE manga_project_asset
    ADD COLUMN spatial_slots_json TEXT NULL COMMENT '场景资产可站位槽位清单 JSON（名称、相对位置、相对高度、朝向参考）';

-- 3. 新增分镜关键帧与候选视频质量控制审核表（同时承接 HUMAN 人工门禁与 VLM 辅助校准）
CREATE TABLE IF NOT EXISTS manga_storyboard_qc_review (
    id                         BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id                 BIGINT        NOT NULL COMMENT '所属项目主键',
    scene_id                   BIGINT        NULL     COMMENT '所属导演场次主键',
    shot_id                    BIGINT        NOT NULL COMMENT '所属分镜主键',
    target_type                VARCHAR(16)   NOT NULL COMMENT '审核对象类型：FRAME / TAKE',
    target_id                  BIGINT        NOT NULL COMMENT '审核对象主键（shot_frame.id 或 shot_take.id）',
    reviewer_type              VARCHAR(16)   NOT NULL COMMENT '审核者类型：HUMAN / VLM',
    verdict                    VARCHAR(24)   NOT NULL COMMENT '审核结论：PASS / REJECT / NEEDS_HUMAN_REVIEW',
    hard_gate_failed           TINYINT(1)    NOT NULL DEFAULT 0 COMMENT '关键事件一票否决硬门禁是否失败',
    first_failure_ms           INT           NULL     COMMENT '首个明显缺陷时间点（毫秒）',
    recommended_rollback_stage VARCHAR(32)   NULL     COMMENT '推荐回退返工阶段（S0_ASSET/S1_SCENE_DIRECTING/S2_SHOT_SPEC/S3_KEYFRAME/S4_ACTION_OR_MODEL/S5_AUDIO_TIMING）',
    vlm_model_name             VARCHAR(160)  NULL     COMMENT 'VLM 辅助质检模型名称（人工审核为空）',
    confidence                 DECIMAL(4, 3) NULL     COMMENT 'VLM 判定置信度（0.000-1.000）',
    event_checks_json          TEXT          NULL     COMMENT '逐条 requiredEvents 核查明细 JSON',
    issues_json                TEXT          NULL     COMMENT '结构化缺陷清单 JSON（维度、时间点、证据、影响、回退阶段）',
    sampled_frames_json        TEXT          NULL     COMMENT '稀疏+触发区间加密抽帧时间点与证据 JSON',
    summary                    TEXT          NULL     COMMENT '总结说明或静音复述要点',
    created_at                 TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at                 TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    created_by                 VARCHAR(64)   NOT NULL DEFAULT 'system',
    updated_by                 VARCHAR(64)   NOT NULL DEFAULT 'system',
    INDEX idx_qc_review_shot_target (project_id, shot_id, target_type, target_id, created_at),
    INDEX idx_qc_review_scene_type (project_id, scene_id, reviewer_type, created_at),
    INDEX idx_qc_review_project_type (project_id, reviewer_type, created_at),
    CONSTRAINT fk_qc_review_shot FOREIGN KEY (shot_id) REFERENCES manga_storyboard_shot (id) ON DELETE CASCADE
) COMMENT = '分镜关键帧与候选视频质量控制审核及 VLM 校准记录表';
