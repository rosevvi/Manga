ALTER TABLE manga_asset_visual
    ADD COLUMN project_style_reference VARCHAR(1024) NULL COMMENT '用户选入的项目画风参考图，使用上传时的稳定路径';
