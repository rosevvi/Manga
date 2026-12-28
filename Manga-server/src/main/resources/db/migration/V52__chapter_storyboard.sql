-- 一章一份分镜。整章重新规划成功前保留已发布的制作稿、计划和导演脚本。
CREATE TABLE manga_storyboard (
    chapter_id BIGINT NOT NULL PRIMARY KEY,
    project_id BIGINT NOT NULL,
    owner_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    story_version BIGINT,
    source_revision BIGINT,
    edition_id BIGINT,
    source_json LONGTEXT,
    plan_json LONGTEXT,
    scripts_json LONGTEXT,
    beat_count INT NOT NULL DEFAULT 0,
    script_count INT NOT NULL DEFAULT 0,
    turn_id BIGINT,
    job_json LONGTEXT,
    planning_log TEXT,
    directing_log TEXT,
    current_beat_id VARCHAR(64),
    completed INT NOT NULL DEFAULT 0,
    total INT NOT NULL DEFAULT 0,
    CONSTRAINT fk_board_chapter FOREIGN KEY (chapter_id) REFERENCES manga_story_chapter(chapter_id) ON DELETE CASCADE
);
CREATE INDEX idx_board_project ON manga_storyboard(project_id);
CREATE INDEX idx_board_owner ON manga_storyboard(owner_id);
