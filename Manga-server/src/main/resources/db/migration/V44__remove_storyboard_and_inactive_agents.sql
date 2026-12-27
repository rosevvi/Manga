-- 删除停用的制作流程。保留原文、渲染剧本、资产图片和用户模型配置。
DROP TABLE manga_storyboard_qc_review;
DROP TABLE manga_storyboard_shot_frame;
DROP TABLE manga_storyboard_shot_take;
DROP TABLE manga_storyboard_dialogue;
DROP TABLE manga_storyboard_shot;
DROP TABLE manga_storyboard_scene;
DROP TABLE manga_timeline_clip;
DROP TABLE manga_timeline_track;
DROP TABLE manga_timeline;
DROP TABLE manga_frame_plan;
DROP TABLE manga_episode_production;
DROP TABLE manga_asset_form;

DELETE FROM manga_studio_draft WHERE draft_key <> 'adaptation';
UPDATE manga_project_workflow SET current_stage = 'ASSETS' WHERE current_stage IN ('STORYBOARD', 'EXPORT');

-- 镜头作业与资产图作业共用任务表。只删除前者及其外键关联记录。
DELETE FROM manga_creative_artifact WHERE shot_id IS NOT NULL
    OR job_id IN (SELECT job_id FROM manga_generation_job WHERE shot_id IS NOT NULL);
DELETE FROM manga_generation_media_object WHERE job_id IN
    (SELECT job_id FROM manga_generation_job WHERE shot_id IS NOT NULL);
DELETE FROM manga_generation_submission_outbox WHERE job_id IN
    (SELECT job_id FROM manga_generation_job WHERE shot_id IS NOT NULL);
DELETE FROM manga_generation_job WHERE shot_id IS NOT NULL;
DELETE FROM manga_generation_capacity WHERE provider = 'VECTRON_MINIMAX';

-- 移除委派树和修复审批，保留项目助手发起子任务使用的 parent_run_id。
ALTER TABLE manga_creative_step
    DROP FOREIGN KEY fk_creative_step_plan,
    DROP FOREIGN KEY fk_manga_creative_step_parent,
    DROP INDEX uk_creative_step_plan_node;
DROP TABLE manga_creative_step_dependency;
DROP TABLE manga_creative_delegation;
DROP TABLE manga_creative_repair_decision;
DROP TABLE manga_creative_run_budget;

-- 分镜和资产提示词曾使用同一操作码，按实际表单字段区分。
CREATE TEMPORARY TABLE retired_runs AS
SELECT run_id FROM manga_creative_run
WHERE operation_type IN (
    'PARSE_SCRIPT', 'GENERATE_CHAPTER_STORYBOARD', 'AUTO_DIRECT_CHAPTER', 'GENERATE_SCRIPT_CHAPTER',
    'GENERATE_SHOT_IMAGE', 'GENERATE_SHOT_VIDEO', 'GENERATE_SHOT_STAGING'
) OR target_type = 'STORYBOARD_SHOT'
OR (operation_type = 'GENERATE_PROMPT_DRAFT' AND run_id IN (
    SELECT run_id FROM manga_creative_step
    WHERE JSON_VALID(input_json)
      AND JSON_VALID(JSON_UNQUOTE(JSON_EXTRACT(input_json, '$.instruction')))
      AND JSON_UNQUOTE(JSON_EXTRACT(JSON_UNQUOTE(JSON_EXTRACT(input_json, '$.instruction')), '$.context.field'))
          IN ('SHOT_CONTENT', 'SHOT_PROMPT', 'SHOT_IMAGE_PROMPT', 'VIDEO_PROMPT', 'VIDEO_NEGATIVE_PROMPT')
));
DELETE FROM manga_agent_state WHERE state_session_id IN
    (SELECT state_session_id FROM manga_agent_session WHERE run_id IN (SELECT run_id FROM retired_runs));
DELETE FROM manga_creative_run_archive WHERE run_id IN (SELECT run_id FROM retired_runs);
DELETE FROM manga_creative_run WHERE run_id IN (SELECT run_id FROM retired_runs);
DROP TEMPORARY TABLE retired_runs;
DELETE FROM manga_creative_change_set WHERE kind IN ('STORYBOARD', 'VIDEO_GENERATION');

ALTER TABLE manga_creative_step
    DROP COLUMN parent_step_id,
    DROP COLUMN delegation_plan_id,
    DROP COLUMN node_key,
    DROP COLUMN delegation_depth,
    DROP COLUMN delegation_round,
    DROP COLUMN continuation_json,
    DROP COLUMN reserved_epoch,
    DROP COLUMN read_result_step_ids_json,
    DROP CHECK ck_manga_creative_step_status;
ALTER TABLE manga_creative_step ADD CONSTRAINT ck_manga_creative_step_status CHECK (status IN (
    'PENDING', 'READY', 'RUNNING', 'WAITING_APPROVAL', 'WAITING_JOB', 'WAITING_CHILDREN',
    'WAITING_RETRY', 'COMPLETED', 'FAILED', 'CANCEL_REQUESTED', 'CANCELLED', 'SKIPPED'
));
ALTER TABLE manga_creative_run DROP COLUMN budget_json;
ALTER TABLE manga_creative_change_set DROP CHECK ck_creative_change_set_kind;
ALTER TABLE manga_creative_change_set ADD CONSTRAINT ck_creative_change_set_kind
    CHECK (kind IN ('SCRIPT', 'IMAGE_GENERATION', 'PROJECT_TASK', 'ASSET_EDIT', 'PROJECT_EDIT'));

ALTER TABLE manga_generation_job DROP CHECK ck_generation_job_target, DROP CHECK ck_generation_job_provider;
ALTER TABLE manga_generation_job
    DROP INDEX idx_generation_shot_history,
    DROP COLUMN shot_id,
    MODIFY COLUMN target_visual_id BIGINT NOT NULL COMMENT '目标资产图片项',
    ADD CONSTRAINT ck_generation_job_provider CHECK (provider IN ('FAKE', 'OPENAI', 'AGNES', 'MINIMAX', 'APIMART'));
ALTER TABLE manga_creative_artifact
    DROP COLUMN shot_id,
    DROP COLUMN adoption_request_revision,
    DROP COLUMN adopted_project_revision,
    DROP COLUMN adopted_at,
    DROP COLUMN adopted_by;
ALTER TABLE manga_generation_media_object DROP COLUMN media_format;
ALTER TABLE manga_project_asset DROP COLUMN spatial_slots_json, DROP COLUMN voice_profile_json;
ALTER TABLE manga_asset_visual
    DROP COLUMN variant_tag,
    DROP COLUMN form_id,
    DROP COLUMN prompt_zh,
    DROP COLUMN negative_prompt_zh;

-- 原定义依赖已删除的工具和协作策略。由内置初始化器发布四个当前定义。
DELETE FROM manga_agent_profile_audit;
DELETE FROM manga_agent_profile_version;
DELETE FROM manga_agent_profile;
