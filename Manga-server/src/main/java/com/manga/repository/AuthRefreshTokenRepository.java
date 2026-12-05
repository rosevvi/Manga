package com.manga.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.manga.entity.AuthRefreshToken;
import com.manga.mapper.AuthRefreshTokenMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 封装刷新令牌的摘要查询、原子轮换消费与按令牌/用户维度吊销。
 */
@Repository
@RequiredArgsConstructor
public class AuthRefreshTokenRepository {

    /** 刷新令牌表 Mapper。 */
    private final AuthRefreshTokenMapper mapper;

    /** 保存新签发的刷新令牌记录。 */
    public void create(AuthRefreshToken token) {
        mapper.insert(token);
    }

    /** 按 SHA-256 摘要查找刷新令牌记录。 */
    public Optional<AuthRefreshToken> findByTokenHash(String tokenHash) {
        return Optional.ofNullable(mapper.selectOne(Wrappers.<AuthRefreshToken>lambdaQuery()
                .eq(AuthRefreshToken::getTokenHash, tokenHash)));
    }

    /**
     * 原子消费当前有效刷新令牌并标记其被新令牌替换；
     * 仅当记录未吊销且未超过滑动/绝对过期时间时生效，天然防止并发重放。
     *
     * @param id 待消费令牌主键
     * @param replacedByHash 继任新令牌摘要
     * @param now 当前时间
     * @param actor 操作人
     * @return 是否成功消费
     */
    public boolean consumeActive(long id, String replacedByHash, LocalDateTime now, String actor) {
        return mapper.update(null, Wrappers.<AuthRefreshToken>lambdaUpdate()
                .eq(AuthRefreshToken::getId, id)
                .isNull(AuthRefreshToken::getRevokedAt)
                .gt(AuthRefreshToken::getExpiresAt, now)
                .gt(AuthRefreshToken::getAbsoluteExpiresAt, now)
                .set(AuthRefreshToken::getRevokedAt, now)
                .set(AuthRefreshToken::getReplacedByHash, replacedByHash)
                .set(AuthRefreshToken::getLastUsedAt, now)
                .set(AuthRefreshToken::getUpdatedBy, actor)) > 0;
    }

    /** 按令牌摘要吊销单条有效刷新令牌（幂等）。 */
    public int revokeByTokenHash(String tokenHash, LocalDateTime now, String actor) {
        return mapper.update(null, Wrappers.<AuthRefreshToken>lambdaUpdate()
                .eq(AuthRefreshToken::getTokenHash, tokenHash)
                .isNull(AuthRefreshToken::getRevokedAt)
                .set(AuthRefreshToken::getRevokedAt, now)
                .set(AuthRefreshToken::getUpdatedBy, actor));
    }

    /** 吊销指定用户的全部有效刷新令牌（用于修改密码或账号禁用场景）。 */
    public int revokeAllByUserId(long userId, LocalDateTime now, String actor) {
        return mapper.update(null, Wrappers.<AuthRefreshToken>lambdaUpdate()
                .eq(AuthRefreshToken::getUserId, userId)
                .isNull(AuthRefreshToken::getRevokedAt)
                .set(AuthRefreshToken::getRevokedAt, now)
                .set(AuthRefreshToken::getUpdatedBy, actor));
    }
}
