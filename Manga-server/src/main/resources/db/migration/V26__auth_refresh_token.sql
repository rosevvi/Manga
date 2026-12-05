-- 新增刷新令牌持久化表，支持安全轮换、登出吊销及修改密码后全端失效。
CREATE TABLE IF NOT EXISTS manga_auth_refresh_token (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键',
    user_id BIGINT NOT NULL COMMENT '所属用户主键',
    family_id VARCHAR(36) NOT NULL COMMENT '登录会话族标识',
    token_hash VARCHAR(64) NOT NULL COMMENT '刷新令牌 SHA-256 十六进制摘要',
    expires_at DATETIME NOT NULL COMMENT '当前刷新令牌滑动过期时间',
    absolute_expires_at DATETIME NOT NULL COMMENT '所属会话族的最长绝对过期时间',
    revoked_at DATETIME NULL COMMENT '轮换或吊销时间',
    replaced_by_hash VARCHAR(64) NULL COMMENT '轮换后的新令牌摘要',
    last_used_at DATETIME NULL COMMENT '最近使用时间',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    created_by VARCHAR(64) NOT NULL COMMENT '创建人',
    updated_by VARCHAR(64) NOT NULL COMMENT '更新人',
    UNIQUE KEY uk_manga_auth_refresh_token_hash (token_hash),
    KEY idx_manga_auth_refresh_token_user_active (user_id, revoked_at, expires_at),
    KEY idx_manga_auth_refresh_token_family (family_id)
);
