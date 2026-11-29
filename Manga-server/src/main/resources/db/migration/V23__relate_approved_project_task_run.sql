ALTER TABLE manga_creative_change_set
    ADD COLUMN task_run_id CHAR(36) NULL COMMENT '由提案审批启动或复用的项目任务运行标识';

CREATE INDEX idx_creative_change_set_task_run ON manga_creative_change_set (task_run_id);
