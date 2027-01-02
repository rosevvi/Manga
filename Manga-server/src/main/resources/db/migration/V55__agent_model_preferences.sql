CREATE TABLE manga_agent_model_preference (
    owner_user_id BIGINT NOT NULL,
    profile_key VARCHAR(64) NOT NULL,
    config_id BIGINT NOT NULL,
    PRIMARY KEY (owner_user_id, profile_key),
    CONSTRAINT fk_agent_model_config FOREIGN KEY (config_id) REFERENCES manga_ai_provider_config(id) ON DELETE CASCADE
);
