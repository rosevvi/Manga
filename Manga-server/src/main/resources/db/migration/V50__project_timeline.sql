-- 一次提交占一轮。工作流在该轮下更新各岗位，不占用聊天的活动运行名额。
CREATE TABLE manga_project_turn (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    kind VARCHAR(40) NOT NULL,
    content LONGTEXT NOT NULL,
    task_id BIGINT,
    run_id VARCHAR(64),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_turn_project FOREIGN KEY (project_id) REFERENCES manga_project(id) ON DELETE CASCADE,
    CONSTRAINT uk_turn_task UNIQUE (task_id),
    CONSTRAINT uk_turn_run UNIQUE (run_id)
);
CREATE INDEX idx_turn_page ON manga_project_turn (project_id, user_id, id);

CREATE TABLE manga_project_turn_stage (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    turn_id BIGINT NOT NULL,
    chapter_id BIGINT,
    chapter_title VARCHAR(512),
    stage_key VARCHAR(100) NOT NULL,
    agent VARCHAR(128) NOT NULL,
    status VARCHAR(24) NOT NULL,
    model VARCHAR(255),
    summary TEXT,
    error_message TEXT,
    started_at TIMESTAMP NULL,
    finished_at TIMESTAMP NULL,
    run_id VARCHAR(64),
    CONSTRAINT fk_stage_turn FOREIGN KEY (turn_id) REFERENCES manga_project_turn(id) ON DELETE CASCADE,
    CONSTRAINT uk_turn_stage UNIQUE (turn_id, chapter_id, stage_key)
);
CREATE INDEX idx_turn_stage_run ON manga_project_turn_stage (run_id);
ALTER TABLE manga_story_chapter ADD COLUMN turn_id BIGINT;
