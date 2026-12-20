-- 删除与唯一索引 uk_manga_creative_event_sequence (run_id, sequence_no) 完全重复的二级索引，减少高频事件写入开销
DROP INDEX idx_manga_creative_event_run_sequence ON manga_creative_event;
