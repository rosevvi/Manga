ALTER TABLE manga_asset_visual
    MODIFY COLUMN prompt VARCHAR(6000) NULL COMMENT '图片正向提示词';
ALTER TABLE manga_asset_visual
    MODIFY COLUMN prompt_zh VARCHAR(6000) NULL COMMENT '图片正向提示词中文译文（用于页面双语查看与编辑，生图使用英文原稿）';
