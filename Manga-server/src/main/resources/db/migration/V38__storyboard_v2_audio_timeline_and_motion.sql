-- ============================================================================
-- Manga 2.0 (自定义能力声明 + P4 固定音色/按需口型/多轨时间线导出 + P5 L4/L5 动作参考与姿态控制)
-- 兼容 MySQL 与 H2(MODE=MySQL)；无冗余表设计，所有列增量平滑追加。
-- ============================================================================

-- 1. 扩展 AI 服务配置表：支持对自定义模型/私有网关显式声明视频能力（不依赖硬编码前缀猜测）
ALTER TABLE manga_ai_provider_config
    ADD COLUMN capability_override_json TEXT NULL COMMENT '用户显式声明的自定义视频/多模态模型能力覆盖 JSON';

-- 2. 扩展项目资产表：角色固定音色档案（TTS 配置、音色 ID、参考音频、语速、情感偏好）
ALTER TABLE manga_project_asset
    ADD COLUMN voice_profile_json TEXT NULL COMMENT '角色固定音色档案 JSON（仅角色资产使用）';

-- 3. 扩展场次独立对白表：多音字校准稿、情感强度、TTS 产物、实测精确时长（供反推镜头时长）
ALTER TABLE manga_storyboard_dialogue
    ADD COLUMN pronunciation_text VARCHAR(2000) NULL COMMENT 'TTS 多音字同音校准稿';
ALTER TABLE manga_storyboard_dialogue
    ADD COLUMN emotion_strength DECIMAL(3, 2) NULL COMMENT 'TTS 情感强度（0.10-0.50）';
ALTER TABLE manga_storyboard_dialogue
    ADD COLUMN audio_artifact_id BIGINT NULL COMMENT 'TTS 对白干声产物主键';
ALTER TABLE manga_storyboard_dialogue
    ADD COLUMN audio_url VARCHAR(1024) NULL COMMENT 'TTS 对白干声播放地址';
ALTER TABLE manga_storyboard_dialogue
    ADD COLUMN actual_duration_ms INT NULL COMMENT '实测音频时长（毫秒），用于反推剪辑与生成时长';
ALTER TABLE manga_storyboard_dialogue
    ADD COLUMN tts_status VARCHAR(24) NOT NULL DEFAULT 'PENDING' COMMENT 'TTS 状态：PENDING/READY/FAILED';

-- 4. 扩展候选视频表：按需 Lip-Sync 产物/跳过原因 + P5 动作/运镜参考视频与 3D 白模姿态元数据
ALTER TABLE manga_storyboard_shot_take
    ADD COLUMN lipsync_artifact_id BIGINT NULL COMMENT '按需口型同步后的视频产物主键';
ALTER TABLE manga_storyboard_shot_take
    ADD COLUMN lipsync_media_url VARCHAR(1024) NULL COMMENT '按需口型同步后的视频播放地址';
ALTER TABLE manga_storyboard_shot_take
    ADD COLUMN lipsync_status VARCHAR(32) NOT NULL DEFAULT 'NOT_REQUIRED' COMMENT '口型状态：NOT_REQUIRED/SKIPPED_MASKED/SKIPPED_OFFSCREEN/SKIPPED_WIDE_SHOT/PENDING/READY/FAILED';
ALTER TABLE manga_storyboard_shot_take
    ADD COLUMN motion_ref_url VARCHAR(1024) NULL COMMENT 'P5 动作/运镜参考视频或白模导出地址';
ALTER TABLE manga_storyboard_shot_take
    ADD COLUMN motion_ref_meta_json TEXT NULL COMMENT 'P5 动作参考、姿态关键帧与 3D 白模预演元数据 JSON';

-- 5. 新增多轨时间线表（按需支持 J/L-Cut、响度归一化、BGM 闪避、字幕与服务端 FFmpeg 自动导出）
CREATE TABLE IF NOT EXISTS manga_timeline (
    id                   BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id           BIGINT       NOT NULL COMMENT '所属项目主键',
    scene_id             BIGINT       NULL     COMMENT '关联导演场次主键（整集时间线可为空）',
    chapter_id           BIGINT       NULL     COMMENT '关联章节主键',
    title                VARCHAR(160) NOT NULL COMMENT '时间线名称',
    fps                  INT          NOT NULL DEFAULT 24 COMMENT '导出帧率',
    width                INT          NOT NULL DEFAULT 1920 COMMENT '导出宽度像素',
    height               INT          NOT NULL DEFAULT 1080 COMMENT '导出高度像素',
    total_duration_ms    INT          NOT NULL DEFAULT 0 COMMENT '当前总时长（毫秒）',
    mix_config_json      TEXT         NULL     COMMENT '混音与字幕参数 JSON（LUFS、BGM 闪避 dB、字幕压制开关）',
    export_status        VARCHAR(24)  NOT NULL DEFAULT 'DRAFT' COMMENT '导出状态：DRAFT/EXPORTING/READY/SCRIPT_ONLY/FAILED',
    exported_artifact_id BIGINT       NULL     COMMENT '成片产物主键',
    exported_media_url   VARCHAR(1024) NULL    COMMENT '成片播放/下载地址',
    export_script        TEXT         NULL     COMMENT '生成的完整 FFmpeg filter_complex 导出命令与 SRT 字幕',
    export_error         VARCHAR(1000) NULL    COMMENT '导出失败或环境诊断说明',
    created_at           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    created_by           VARCHAR(64)  NOT NULL DEFAULT 'system',
    updated_by           VARCHAR(64)  NOT NULL DEFAULT 'system',
    INDEX idx_timeline_project_scene (project_id, scene_id, updated_at),
    CONSTRAINT fk_timeline_project FOREIGN KEY (project_id) REFERENCES manga_project (id) ON DELETE CASCADE
) COMMENT = '漫剧多轨精剪时间线与成片导出主表';

CREATE TABLE IF NOT EXISTS manga_timeline_track (
    id              BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id      BIGINT       NOT NULL COMMENT '所属项目主键',
    timeline_id     BIGINT       NOT NULL COMMENT '所属时间线主键',
    track_type      VARCHAR(24)  NOT NULL COMMENT '轨道类型：VIDEO/DIALOGUE/SFX/BGM/SUBTITLE',
    name            VARCHAR(80)  NOT NULL COMMENT '轨道展示名称',
    sort_order      INT          NOT NULL DEFAULT 1 COMMENT '轨道排序',
    volume_db       DECIMAL(5,2) NOT NULL DEFAULT 0.00 COMMENT '轨道增益（dB）',
    muted           TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否静音',
    ducking_enabled TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否启用对白触发自动闪避（BGM 轨使用）',
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_timeline_track_tl (project_id, timeline_id, sort_order),
    CONSTRAINT fk_timeline_track_timeline FOREIGN KEY (timeline_id) REFERENCES manga_timeline (id) ON DELETE CASCADE
) COMMENT = '多轨时间线轨道定义表';

CREATE TABLE IF NOT EXISTS manga_timeline_clip (
    id                   BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id           BIGINT        NOT NULL COMMENT '所属项目主键',
    timeline_id          BIGINT        NOT NULL COMMENT '所属时间线主键',
    track_id             BIGINT        NOT NULL COMMENT '所属轨道主键',
    shot_id              BIGINT        NULL     COMMENT '关联镜头主键（视频片段）',
    take_id              BIGINT        NULL     COMMENT '关联候选视频主键（保留各自裁切区间）',
    dialogue_id          BIGINT        NULL     COMMENT '关联独立对白主键（支持 J/L-Cut 跨镜）',
    artifact_id          BIGINT        NULL     COMMENT '复用媒体产物主键',
    media_url            VARCHAR(1024) NULL     COMMENT '片段媒体地址',
    timeline_start_ms    INT           NOT NULL DEFAULT 0 COMMENT '时间线入点（毫秒）',
    timeline_end_ms      INT           NOT NULL DEFAULT 0 COMMENT '时间线出点（毫秒）',
    source_trim_start_ms INT           NOT NULL DEFAULT 0 COMMENT '源素材裁切入点（毫秒）',
    source_trim_end_ms   INT           NULL     COMMENT '源素材裁切出点（毫秒）',
    gain_db              DECIMAL(5,2)  NOT NULL DEFAULT 0.00 COMMENT '片段音量微调（dB）',
    fade_in_ms           INT           NOT NULL DEFAULT 0 COMMENT '淡入时长（毫秒）',
    fade_out_ms          INT           NOT NULL DEFAULT 0 COMMENT '淡出时长（毫秒）',
    text_content         VARCHAR(2000) NULL     COMMENT '字幕文本或音效标签',
    sort_order           INT           NOT NULL DEFAULT 1 COMMENT '轨内顺序',
    created_at           TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_timeline_clip_tl_track (project_id, timeline_id, track_id, timeline_start_ms),
    CONSTRAINT fk_timeline_clip_track FOREIGN KEY (track_id) REFERENCES manga_timeline_track (id) ON DELETE CASCADE
) COMMENT = '多轨时间线素材片段表';
