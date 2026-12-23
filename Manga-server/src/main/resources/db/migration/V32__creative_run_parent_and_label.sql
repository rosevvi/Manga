-- 为 CreativeRun 增加父子任务关联与可读目标标签：
-- 1) 章节资产提取自动触发的「美术概念深化」等子任务通过 parent_run_id 挂在父任务下，不再平铺刷屏顶层项目任务列表；
-- 2) target_label 记录资产名/镜头名等目标名称，供项目任务列表与子任务面板直接呈现。
ALTER TABLE manga_creative_run
    ADD COLUMN parent_run_id VARCHAR(64) NULL COMMENT '可选父运行标识，非空表示挂在父任务下的子任务' AFTER conversation_id;
ALTER TABLE manga_creative_run
    ADD COLUMN target_label VARCHAR(120) NULL COMMENT '可读目标名称（如资产名、镜头标题等）' AFTER target_id;
CREATE INDEX idx_creative_run_parent ON manga_creative_run (parent_run_id, id);
