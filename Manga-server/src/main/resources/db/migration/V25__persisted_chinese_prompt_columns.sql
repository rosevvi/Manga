ALTER TABLE manga_asset_visual
    ADD COLUMN prompt_zh VARCHAR(4000) NULL COMMENT '图片正向提示词中文译文（用于页面双语查看与编辑，生图使用英文原稿）';

ALTER TABLE manga_asset_visual
    ADD COLUMN negative_prompt_zh VARCHAR(1000) NULL COMMENT '图片负面约束提示词中文译文';

ALTER TABLE manga_storyboard_shot
    ADD COLUMN video_prompt_zh TEXT NULL COMMENT '镜头视频提示词中文译文（用于页面双语查看与编辑，生视频使用英文原稿）';
