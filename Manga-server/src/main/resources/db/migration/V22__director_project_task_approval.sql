-- 项目任务沿用既有提案、审批结果和创作运行，扩展既有类型约束。
ALTER TABLE manga_creative_change_set DROP CONSTRAINT ck_creative_change_set_kind;
ALTER TABLE manga_creative_change_set ADD CONSTRAINT ck_creative_change_set_kind
    CHECK (kind IN ('SCRIPT', 'STORYBOARD', 'IMAGE_GENERATION', 'VIDEO_GENERATION', 'PROJECT_TASK', 'ASSET_EDIT', 'PROJECT_EDIT'));
