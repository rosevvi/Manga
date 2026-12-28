-- 项目主体跨章节复用，场景的叙事空间参与消歧。
ALTER TABLE manga_project_asset ADD COLUMN aliases_json TEXT;
ALTER TABLE manga_project_asset ADD COLUMN scene_reality_type VARCHAR(24);
ALTER TABLE manga_project_asset ADD COLUMN role_importance VARCHAR(16);

-- 手动关联在重复识别时保留。每个章节独立维护其引用的稿件、场次和依据。
ALTER TABLE manga_script_chapter_asset_ref ADD COLUMN recognized BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE manga_script_chapter_asset_ref ADD COLUMN evidence_json LONGTEXT;

CREATE TABLE manga_asset_variant (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    asset_id BIGINT NOT NULL,
    state_name VARCHAR(120) NOT NULL,
    clue TEXT,
    relation_text TEXT,
    actions TEXT,
    description LONGTEXT,
    anchors_json TEXT,
    edited BOOLEAN NOT NULL DEFAULT FALSE,
    revision BIGINT NOT NULL DEFAULT 1,
    CONSTRAINT fk_asset_variant_owner FOREIGN KEY (asset_id) REFERENCES manga_project_asset(id) ON DELETE CASCADE,
    CONSTRAINT uk_asset_variant_state UNIQUE (asset_id, state_name)
);
