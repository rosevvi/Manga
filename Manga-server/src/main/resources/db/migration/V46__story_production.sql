-- 每章一条制作进度，解析结果只包含截至该章的故事信息。
CREATE TABLE manga_story_chapter (
    chapter_id BIGINT NOT NULL PRIMARY KEY,
    project_id BIGINT NOT NULL,
    owner_id BIGINT NOT NULL,
    version BIGINT NOT NULL DEFAULT 1,
    source_revision BIGINT NOT NULL,
    analysis_status VARCHAR(16) NOT NULL,
    writing_status VARCHAR(16) NOT NULL,
    analysis_log LONGTEXT,
    writing_log LONGTEXT,
    analysis_json LONGTEXT,
    feedback TEXT,
    edition_id BIGINT,
    scene_count INT,
    current_synopsis TEXT,
    production_mode VARCHAR(16),
    CONSTRAINT fk_story_chapter FOREIGN KEY (chapter_id) REFERENCES manga_project_script_chapter(id) ON DELETE CASCADE
);
CREATE INDEX idx_story_progress ON manga_story_chapter(project_id,analysis_status,writing_status);

-- 每次成功发布均写入一个不可变快照。场次和内容编号由服务端分配，可在不同稿件间追踪。
CREATE TABLE manga_script_edition (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    chapter_id BIGINT NOT NULL,
    source_revision BIGINT NOT NULL,
    parent_id BIGINT,
    edition_number INT NOT NULL,
    restored_from BIGINT,
    raw_content LONGTEXT NOT NULL,
    script_json LONGTEXT NOT NULL,
    edited BOOLEAN NOT NULL,
    profile_version BIGINT,
    model VARCHAR(255),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_edition_chapter FOREIGN KEY (chapter_id) REFERENCES manga_project_script_chapter(id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX uk_edition_number ON manga_script_edition(chapter_id,edition_number);

-- 手工修订与逐章自动生成的概述分开保存。
CREATE TABLE manga_story_overview (
    project_id BIGINT NOT NULL PRIMARY KEY,
    revision BIGINT NOT NULL DEFAULT 1,
    through_chapter_id BIGINT,
    overrides_json LONGTEXT,
    CONSTRAINT fk_overview_project FOREIGN KEY (project_id) REFERENCES manga_project(id) ON DELETE CASCADE
);
