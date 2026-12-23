-- 新调用仅记录状态与用量，历史金额继续留存以供离线核查。
ALTER TABLE manga_model_call_ledger
    MODIFY COLUMN reserved_usd DECIMAL(20,8) NULL COMMENT '历史规划预留 USD，新调用不写入';
