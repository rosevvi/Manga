ALTER TABLE manga_asset_visual
    MODIFY COLUMN prompt VARCHAR(4000) NULL COMMENT '图片正向提示词';

ALTER TABLE manga_asset_visual
    MODIFY COLUMN negative_prompt VARCHAR(1000) NULL COMMENT '图片负面约束提示词';

ALTER TABLE manga_ai_provider_config
    ADD COLUMN web_search_mode VARCHAR(32) NOT NULL DEFAULT 'DISABLED' COMMENT '文本模型联网搜索模式';

ALTER TABLE manga_ai_provider_config
    ADD CONSTRAINT ck_ai_model_web_search_mode CHECK (web_search_mode IN (
        'DISABLED', 'AUTO', 'OPENAI_WEB_SEARCH_OPTIONS', 'ENABLE_SEARCH_FLAG'
    ));
