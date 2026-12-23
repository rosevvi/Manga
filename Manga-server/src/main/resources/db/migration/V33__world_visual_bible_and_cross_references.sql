-- 1) 项目表新增世界美术圣经（结构化 JSON）与项目级画风锚点图片项指针；
-- 2) 项目资产表新增场景归属母场景指针与空间方位描述，支撑母场景到子场景的拓扑联动；
-- 3) 图片参考关系表新增参考图作用角色，区分主体一致、画风锚点与场景联动。
ALTER TABLE manga_project
    ADD COLUMN world_visual_bible_json TEXT NULL COMMENT '项目级世界美术圣经结构化 JSON' AFTER art_style_image_url;
ALTER TABLE manga_project
    ADD COLUMN style_anchor_visual_id BIGINT NULL COMMENT '项目级画风锚点图片项主键' AFTER world_visual_bible_json;

ALTER TABLE manga_project_asset
    ADD COLUMN parent_asset_id BIGINT NULL COMMENT '场景归属母场景资产主键（仅场景使用）' AFTER primary_visual_id;
ALTER TABLE manga_project_asset
    ADD COLUMN spatial_relation VARCHAR(300) NULL COMMENT '场景相对母场景或周边地点的空间方位与衔接描述' AFTER parent_asset_id;
CREATE INDEX idx_project_asset_parent ON manga_project_asset (project_id, parent_asset_id);

ALTER TABLE manga_asset_visual_reference
    ADD COLUMN reference_role VARCHAR(32) NOT NULL DEFAULT 'SUBJECT' COMMENT '参考图作用角色：SUBJECT/STYLE_ANCHOR/WORLD_ENV' AFTER reference_visual_id;
