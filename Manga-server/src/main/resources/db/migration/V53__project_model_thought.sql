-- 单独读取模型公开返回的分析，不随项目会话列表轮询，也不拼回模型上下文。
CREATE TABLE manga_project_model_thought (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    stage_id BIGINT NOT NULL,
    label VARCHAR(512),
    analysis_text LONGTEXT NOT NULL,
    CONSTRAINT fk_thought_stage FOREIGN KEY (stage_id) REFERENCES manga_project_turn_stage(id) ON DELETE CASCADE
);
CREATE INDEX idx_model_thought_stage ON manga_project_model_thought (stage_id, id);
