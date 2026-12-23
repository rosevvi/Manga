ALTER TABLE manga_asset_visual
    MODIFY COLUMN prompt TEXT NULL COMMENT '图片正向提示词';
ALTER TABLE manga_asset_visual
    MODIFY COLUMN prompt_zh TEXT NULL COMMENT '图片正向提示词中文译文（用于页面双语查看与编辑，切换中文时可直接发送）';

ALTER TABLE manga_storyboard_shot
    MODIFY COLUMN notes TEXT NULL COMMENT '分镜导演演出方案与制作备注';
