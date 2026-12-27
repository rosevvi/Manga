-- 只清理已下线的文本生成任务。已保存的设定、提示词、美术圣经和图片都保留。
DELETE FROM manga_agent_state
WHERE state_session_id IN (
    SELECT state_session_id FROM manga_agent_session WHERE run_id IN (
        SELECT run_id FROM manga_creative_run
        WHERE operation_type IN ('GENERATE_PROMPT_DRAFT', 'ENHANCE_ASSET_CONCEPT', 'GENERATE_WORLD_BIBLE')
    )
);
DELETE FROM manga_creative_run_archive
WHERE run_id IN (
    SELECT run_id FROM manga_creative_run
    WHERE operation_type IN ('GENERATE_PROMPT_DRAFT', 'ENHANCE_ASSET_CONCEPT', 'GENERATE_WORLD_BIBLE')
);
DELETE FROM manga_creative_run
WHERE operation_type IN ('GENERATE_PROMPT_DRAFT', 'ENHANCE_ASSET_CONCEPT', 'GENERATE_WORLD_BIBLE');

-- 项目助手的旧版本引用已删除的工具。保留助手身份和启停设置，由内置初始化器重新发布。
DELETE FROM manga_agent_profile_audit WHERE profile_key IN ('prompt_designer', 'asset_concept_designer');
DELETE FROM manga_agent_profile_version WHERE profile_key IN ('prompt_designer', 'asset_concept_designer');
DELETE FROM manga_agent_profile WHERE profile_key IN ('prompt_designer', 'asset_concept_designer');
UPDATE manga_agent_profile SET active_version = NULL, last_version = 0
WHERE profile_key = 'manga_director' AND active_version IN (
    SELECT version_no FROM manga_agent_profile_version
    WHERE profile_key = 'manga_director' AND definition_json LIKE '%start_prompt_draft%'
);
DELETE FROM manga_agent_profile_version
WHERE profile_key = 'manga_director' AND definition_json LIKE '%start_prompt_draft%';

ALTER TABLE manga_creative_run DROP INDEX idx_creative_run_parent;
ALTER TABLE manga_creative_run DROP COLUMN parent_run_id;
ALTER TABLE manga_creative_run DROP COLUMN target_label;
