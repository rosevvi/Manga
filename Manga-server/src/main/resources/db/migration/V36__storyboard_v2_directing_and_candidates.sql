-- Manga 2.0 导演场次、跨镜对白、分镜人物状态、关键帧版本与候选视频表。
-- 兼容 MySQL 与 H2(MODE=MySQL)；保留原剧本场景、对白与分镜表，复用生成作业与产物存储。

CREATE TABLE IF NOT EXISTS manga_storyboard_scene (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '导演场次主键',
    project_id BIGINT NOT NULL COMMENT '所属项目主键',
    chapter_id BIGINT NULL COMMENT '所属章节主键',
    script_scene_id BIGINT NULL COMMENT '来源剧本场景主键，允许同一剧本场景拆分为多个导演场次',
    scene_asset_id BIGINT NULL COMMENT '关联项目场景资产主键',
    sort_order INT NOT NULL DEFAULT 1 COMMENT '场次排序序号',
    scene_code VARCHAR(32) NOT NULL COMMENT '场次编号（如 SCENE-001）',
    title VARCHAR(120) NOT NULL COMMENT '场次展示标题（仅作展示，修改不触发下游标脏）',
    reality_mode VARCHAR(32) NOT NULL DEFAULT 'PHYSICAL' COMMENT '叙事时空：PHYSICAL/FLASHBACK/INNER_SPACE/HALLUCINATION/VOICEOVER_MONTAGE',
    core_conflict VARCHAR(500) NULL COMMENT '本场核心冲突',
    perspective VARCHAR(200) NULL COMMENT '叙事视角与空间基调',
    emotional_arc VARCHAR(300) NULL COMMENT '整场情绪推进弧线',
    lighting_direction VARCHAR(200) NULL COMMENT '时间、天气与主光源方向',
    spatial_axis VARCHAR(400) NULL COMMENT '180度空间轴线及角色相对位置与高度关系',
    directing_notes_json TEXT NULL COMMENT '导演卡扩展 JSON（观众注意点、排除项、角色初始状态、允许改编范围）',
    content_version INT NOT NULL DEFAULT 1 COMMENT '实质视觉语义版本（无关展示字段变更不递增）',
    semantic_hash CHAR(64) NULL COMMENT '实质语义字段 SHA-256 指纹',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    created_by VARCHAR(64) NOT NULL COMMENT '创建人标识',
    updated_by VARCHAR(64) NOT NULL COMMENT '更新人标识',
    PRIMARY KEY (id),
    INDEX idx_storyboard_scene_project_chapter (project_id, chapter_id, sort_order),
    INDEX idx_storyboard_scene_script (project_id, script_scene_id),
    CONSTRAINT fk_storyboard_scene_project FOREIGN KEY (project_id) REFERENCES manga_project (id) ON DELETE CASCADE,
    CONSTRAINT fk_storyboard_scene_script FOREIGN KEY (script_scene_id) REFERENCES manga_project_script_scene (id) ON DELETE SET NULL,
    CONSTRAINT fk_storyboard_scene_asset FOREIGN KEY (scene_asset_id) REFERENCES manga_project_asset (id) ON DELETE SET NULL
) COMMENT = '分镜导演场次表';

CREATE TABLE IF NOT EXISTS manga_storyboard_dialogue (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '场次对白主键',
    project_id BIGINT NOT NULL COMMENT '所属项目主键',
    scene_id BIGINT NOT NULL COMMENT '所属导演场次主键',
    script_dialogue_id BIGINT NULL COMMENT '来源剧本对白主键',
    speaker_asset_id BIGINT NULL COMMENT '说话角色资产主键，旁白可为空',
    speaker_name VARCHAR(120) NULL COMMENT '说话人展示名称',
    dialogue_type VARCHAR(24) NOT NULL DEFAULT 'DIALOGUE' COMMENT '对白类型：DIALOGUE/VOICEOVER/INNER_MONOLOGUE',
    spoken_text VARCHAR(2000) NOT NULL COMMENT '对白或旁白原文',
    delivery_tone VARCHAR(120) NULL COMMENT '语气与表演副文本',
    start_offset_ms INT NULL COMMENT '场次时间线起始偏移（毫秒），支持跨镜头落点',
    end_offset_ms INT NULL COMMENT '场次时间线结束偏移（毫秒）',
    sort_order INT NOT NULL DEFAULT 1 COMMENT '场次内对白顺序',
    content_version INT NOT NULL DEFAULT 1 COMMENT '实质语义版本（台词、说话人或语气变更时递增）',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    created_by VARCHAR(64) NOT NULL COMMENT '创建人标识',
    updated_by VARCHAR(64) NOT NULL COMMENT '更新人标识',
    PRIMARY KEY (id),
    INDEX idx_storyboard_dialogue_scene (scene_id, sort_order),
    INDEX idx_storyboard_dialogue_project (project_id, scene_id),
    CONSTRAINT fk_storyboard_dialogue_scene FOREIGN KEY (scene_id) REFERENCES manga_storyboard_scene (id) ON DELETE CASCADE,
    CONSTRAINT fk_storyboard_dialogue_script FOREIGN KEY (script_dialogue_id) REFERENCES manga_project_script_dialogue (id) ON DELETE SET NULL,
    CONSTRAINT fk_storyboard_dialogue_speaker FOREIGN KEY (speaker_asset_id) REFERENCES manga_project_asset (id) ON DELETE SET NULL
) COMMENT = '导演场次独立对白时间线表';

ALTER TABLE manga_storyboard_shot ADD COLUMN scene_id BIGINT NULL COMMENT '所属导演场次主键' AFTER chapter_id;
ALTER TABLE manga_storyboard_shot ADD COLUMN purpose VARCHAR(300) NULL COMMENT '镜头叙事目的（观众本镜应看懂什么）' AFTER title;
ALTER TABLE manga_storyboard_shot ADD COLUMN reality_mode VARCHAR(32) NULL COMMENT '单镜叙事时空覆盖，为空时继承场次' AFTER purpose;
ALTER TABLE manga_storyboard_shot ADD COLUMN drive_mode VARCHAR(24) NOT NULL DEFAULT 'I2V' COMMENT '视频驱动模式：I2V/FLF2V/MOTION_REF/MULTI_REF/TEXT' AFTER camera_movement;
ALTER TABLE manga_storyboard_shot ADD COLUMN motion_difficulty VARCHAR(8) NOT NULL DEFAULT 'L2' COMMENT '动作复杂度分级：L1-L5' AFTER drive_mode;
ALTER TABLE manga_storyboard_shot ADD COLUMN start_state VARCHAR(600) NULL COMMENT '起点静态状态（留动作余量）' AFTER content;
ALTER TABLE manga_storyboard_shot ADD COLUMN core_change VARCHAR(600) NULL COMMENT '本镜唯一核心动作或情绪变化' AFTER start_state;
ALTER TABLE manga_storyboard_shot ADD COLUMN end_state VARCHAR(600) NULL COMMENT '终点静态状态' AFTER core_change;
ALTER TABLE manga_storyboard_shot ADD COLUMN continuity_state_json TEXT NULL COMMENT '跨镜人物状态与摄影触发契约 JSON（姿态/朝向/持物手/道具/造型版本/触发器/必露元素/禁令）' AFTER end_state;
ALTER TABLE manga_storyboard_shot ADD COLUMN edit_duration_ms INT NULL COMMENT '剪辑目标采用时长（毫秒）' AFTER duration_seconds;
ALTER TABLE manga_storyboard_shot ADD COLUMN generation_duration_ms INT NULL COMMENT '供应商生成时长（毫秒）' AFTER edit_duration_ms;
ALTER TABLE manga_storyboard_shot ADD COLUMN adopted_first_frame_id BIGINT NULL COMMENT '当前采用的首帧记录主键' AFTER image_artifact_id;
ALTER TABLE manga_storyboard_shot ADD COLUMN adopted_last_frame_id BIGINT NULL COMMENT '当前采用的尾帧记录主键' AFTER adopted_first_frame_id;
ALTER TABLE manga_storyboard_shot ADD COLUMN adopted_take_id BIGINT NULL COMMENT '当前采用的候选视频记录主键' AFTER adopted_last_frame_id;
ALTER TABLE manga_storyboard_shot ADD COLUMN content_version INT NOT NULL DEFAULT 1 COMMENT '实质视觉语义版本（无关展示信息修改不递增）' AFTER status;
ALTER TABLE manga_storyboard_shot ADD COLUMN semantic_hash CHAR(64) NULL COMMENT '实质语义字段 SHA-256 指纹' AFTER content_version;
CREATE INDEX idx_storyboard_shot_scene_order ON manga_storyboard_shot (project_id, scene_id, sort_order);
ALTER TABLE manga_storyboard_shot ADD CONSTRAINT fk_storyboard_shot_scene FOREIGN KEY (scene_id) REFERENCES manga_storyboard_scene (id) ON DELETE SET NULL;

CREATE TABLE IF NOT EXISTS manga_storyboard_shot_frame (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '分镜关键帧版本主键',
    project_id BIGINT NOT NULL COMMENT '所属项目主键',
    shot_id BIGINT NOT NULL COMMENT '所属分镜镜头主键',
    frame_role VARCHAR(16) NOT NULL COMMENT '帧用途：FIRST/LAST',
    version_no INT NOT NULL COMMENT '同镜头同用途递增版本号',
    generation_job_id BIGINT NULL COMMENT '关联生成作业表主键 manga_generation_job.id（非业务 job_id）',
    artifact_id BIGINT NULL COMMENT '复用平台产物主键 manga_creative_artifact.id',
    media_url VARCHAR(1024) NULL COMMENT '图片存储地址（优先关联 artifact_id，兼容手动上传）',
    prompt_draft TEXT NULL COMMENT '页面草稿提示词',
    submitted_prompt TEXT NULL COMMENT '最终编译提交给供应商的提示词',
    input_snapshot_json LONGTEXT NULL COMMENT '不可变输入快照 JSON（场次/分镜/资产/对白/模型配置版本与参考顺序）',
    dependency_refs_json TEXT NULL COMMENT '精确上游依赖引用 JSON，用于精准判断是否过期',
    review_status VARCHAR(24) NOT NULL DEFAULT 'PENDING' COMMENT '人工/辅助审核结果：PENDING/APPROVED/REJECTED',
    review_note VARCHAR(1000) NULL COMMENT '审核说明或返工原因',
    stale BOOLEAN NOT NULL DEFAULT FALSE COMMENT '上游依赖是否过期（与生成状态和审核结果分开记录）',
    stale_reason VARCHAR(500) NULL COMMENT '依赖过期待复核说明',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    created_by VARCHAR(64) NOT NULL COMMENT '创建人标识',
    updated_by VARCHAR(64) NOT NULL COMMENT '更新人标识',
    PRIMARY KEY (id),
    CONSTRAINT uk_shot_frame_version UNIQUE (shot_id, frame_role, version_no),
    INDEX idx_shot_frame_project_shot (project_id, shot_id, frame_role, id),
    INDEX idx_shot_frame_job (generation_job_id),
    CONSTRAINT fk_shot_frame_shot FOREIGN KEY (shot_id) REFERENCES manga_storyboard_shot (id) ON DELETE CASCADE,
    CONSTRAINT fk_shot_frame_job FOREIGN KEY (generation_job_id) REFERENCES manga_generation_job (id) ON DELETE SET NULL,
    CONSTRAINT fk_shot_frame_artifact FOREIGN KEY (artifact_id) REFERENCES manga_creative_artifact (id) ON DELETE SET NULL
) COMMENT = '分镜首尾关键帧多版本表';

CREATE TABLE IF NOT EXISTS manga_storyboard_shot_take (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '分镜候选视频主键',
    project_id BIGINT NOT NULL COMMENT '所属项目主键',
    shot_id BIGINT NOT NULL COMMENT '所属分镜镜头主键',
    take_no INT NOT NULL COMMENT '同镜头递增候选序号',
    experiment_group VARCHAR(32) NULL COMMENT 'P0 对照实验组标识（如 A/B/C/D/E/PROD）',
    drive_mode VARCHAR(24) NOT NULL DEFAULT 'I2V' COMMENT '本次生成实际驱动模式',
    generation_job_id BIGINT NULL COMMENT '关联生成作业表主键 manga_generation_job.id（非业务 job_id）',
    artifact_id BIGINT NULL COMMENT '复用平台产物主键 manga_creative_artifact.id',
    media_url VARCHAR(1024) NULL COMMENT '视频存储地址（优先关联 artifact_id）',
    provider_key VARCHAR(32) NULL COMMENT '供应商路由键',
    model_name VARCHAR(160) NULL COMMENT '实际模型编码',
    generation_seconds INT NULL COMMENT '供应商实际生成时长（秒）',
    trim_start_ms INT NOT NULL DEFAULT 0 COMMENT '当前候选的剪辑入点（毫秒），切换候选保留各自裁切区间',
    trim_end_ms INT NULL COMMENT '当前候选的剪辑出点（毫秒），为空表示播放至片尾',
    prompt_draft TEXT NULL COMMENT '页面原始动作稿',
    submitted_prompt TEXT NULL COMMENT '最终编译提交给供应商的脱敏提示词',
    input_snapshot_json LONGTEXT NULL COMMENT '不可变输入快照 JSON（含首尾帧、资产顺序、分辨率、种子与配置版本）',
    dependency_refs_json TEXT NULL COMMENT '精确上游依赖引用 JSON，用于精准判断是否过期',
    review_status VARCHAR(24) NOT NULL DEFAULT 'PENDING' COMMENT '审核结果：PENDING/APPROVED/REJECTED',
    evaluation_json TEXT NULL COMMENT '对照实验与复盘评估 JSON（静音复述、动作完成率、失败时间点、费用耗时）',
    stale BOOLEAN NOT NULL DEFAULT FALSE COMMENT '上游依赖是否过期（上游修改后已采用视频仍可播放，仅提示待复核）',
    stale_reason VARCHAR(500) NULL COMMENT '依赖过期待复核说明',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    created_by VARCHAR(64) NOT NULL COMMENT '创建人标识',
    updated_by VARCHAR(64) NOT NULL COMMENT '更新人标识',
    PRIMARY KEY (id),
    CONSTRAINT uk_shot_take_no UNIQUE (shot_id, take_no),
    INDEX idx_shot_take_project_shot (project_id, shot_id, id),
    INDEX idx_shot_take_job (generation_job_id),
    CONSTRAINT fk_shot_take_shot FOREIGN KEY (shot_id) REFERENCES manga_storyboard_shot (id) ON DELETE CASCADE,
    CONSTRAINT fk_shot_take_job FOREIGN KEY (generation_job_id) REFERENCES manga_generation_job (id) ON DELETE SET NULL,
    CONSTRAINT fk_shot_take_artifact FOREIGN KEY (artifact_id) REFERENCES manga_creative_artifact (id) ON DELETE SET NULL
) COMMENT = '分镜候选视频多版本表';
