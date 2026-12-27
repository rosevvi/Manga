CREATE TABLE manga_episode_production (
    chapter_id BIGINT NOT NULL PRIMARY KEY,
    project_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    revision INT NOT NULL DEFAULT 1,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    document LONGTEXT NOT NULL,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    INDEX idx_episode_active (active, updated_at),
    INDEX idx_episode_project (project_id),
    CONSTRAINT fk_episode_chapter FOREIGN KEY (chapter_id) REFERENCES manga_project_script_chapter (id) ON DELETE CASCADE
) COMMENT '章节成集，预演、拍摄清单与剪辑历史';
