package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 持久化刷新令牌记录，用于无感续期访问令牌、单次轮换与登出/改密吊销。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("manga_auth_refresh_token")
public class AuthRefreshToken {

    /** 记录主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属用户主键。 */
    private Long userId;
    /** 所属登录会话族标识，同一次登录连续轮换共享同一族标识。 */
    private String familyId;
    /** 原始刷新令牌的 SHA-256 十六进制摘要，数据库绝不保存明文令牌。 */
    private String tokenHash;
    /** 当前刷新令牌的滑动过期时间。 */
    private LocalDateTime expiresAt;
    /** 所属会话族允许连续续期的最长绝对过期时间。 */
    private LocalDateTime absoluteExpiresAt;
    /** 令牌被轮换消费或主动吊销的时间，为空表示仍处于有效态。 */
    private LocalDateTime revokedAt;
    /** 轮换后继任令牌的摘要，用于审计追踪。 */
    private String replacedByHash;
    /** 最近一次参与续期的时间。 */
    private LocalDateTime lastUsedAt;
    /** 创建时间。 */
    private LocalDateTime createdAt;
    /** 最后更新时间。 */
    private LocalDateTime updatedAt;
    /** 创建操作人。 */
    private String createdBy;
    /** 最后更新操作人。 */
    private String updatedBy;
}
