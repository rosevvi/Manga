CREATE TABLE manga_frame_plan (
    id VARCHAR(36) PRIMARY KEY,
    project_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    document LONGTEXT NOT NULL,
    confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_frame_plan_project FOREIGN KEY (project_id) REFERENCES manga_project (id) ON DELETE CASCADE
);

CREATE TABLE manga_studio_draft (
    project_id BIGINT NOT NULL,
    draft_key VARCHAR(100) NOT NULL,
    document LONGTEXT NOT NULL,
    PRIMARY KEY (project_id, draft_key),
    CONSTRAINT fk_studio_draft_project FOREIGN KEY (project_id) REFERENCES manga_project (id) ON DELETE CASCADE
);

CREATE TABLE manga_asset_form (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    project_asset_id BIGINT NOT NULL,
    name VARCHAR(120) NOT NULL,
    description TEXT,
    primary_visual_id BIGINT,
    UNIQUE KEY uk_asset_form (project_asset_id, name),
    CONSTRAINT fk_form_asset FOREIGN KEY (project_asset_id) REFERENCES manga_project_asset (id) ON DELETE CASCADE
);

ALTER TABLE manga_asset_visual ADD COLUMN form_id BIGINT;
ALTER TABLE manga_project_script_scene ADD COLUMN adaptation_json LONGTEXT;
ALTER TABLE manga_project_script_dialogue ADD COLUMN origin VARCHAR(24);

-- 用户上传的定妆图同样具有独立版本，但不创建虚构的模型作业。
ALTER TABLE manga_creative_artifact
    MODIFY job_id CHAR(36) NULL,
    MODIFY run_id CHAR(36) NULL,
    MODIFY step_id CHAR(36) NULL,
    MODIFY change_set_id CHAR(36) NULL,
    ADD COLUMN uploaded_visual_id BIGINT NULL,
    ADD INDEX idx_uploaded_visual (project_id, uploaded_visual_id);
