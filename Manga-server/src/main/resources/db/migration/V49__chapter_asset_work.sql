-- 每章保留当前制作版本的资产进度，任务、取消和失败记录由创作运行管理。
CREATE TABLE manga_chapter_asset_work (
    chapter_id BIGINT PRIMARY KEY,
    run_id VARCHAR(64) NOT NULL,
    story_version BIGINT NOT NULL,
    recognition_model VARCHAR(255),
    design_model VARCHAR(255),
    started_at TIMESTAMP NULL,
    identified_at TIMESTAMP NULL,
    design_started_at TIMESTAMP NULL,
    finished_at TIMESTAMP NULL,
    asset_count INT NOT NULL DEFAULT 0,
    design_total INT NOT NULL DEFAULT 0,
    design_done INT NOT NULL DEFAULT 0,
    target_label VARCHAR(512),
    CONSTRAINT fk_asset_work_chapter FOREIGN KEY (chapter_id) REFERENCES manga_story_chapter(chapter_id) ON DELETE CASCADE
);

-- 旧识别师要求调用已移除的两项写入工具，改为由系统初始化结构化识别协议。
DELETE FROM manga_agent_profile_version WHERE profile_key = 'chapter_asset_extractor';
UPDATE manga_agent_profile SET active_version = NULL, last_version = 0 WHERE profile_key = 'chapter_asset_extractor';

-- 结构化任务统一使用步骤的最终输出。
ALTER TABLE manga_creative_step DROP COLUMN result_json;
