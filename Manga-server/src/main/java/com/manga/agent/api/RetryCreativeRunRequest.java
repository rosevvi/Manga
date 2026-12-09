package com.manga.agent.api;

import jakarta.validation.constraints.Size;

/**
 * 发起 Creative Run 重试时的可选幂等请求体。
 */
public record RetryCreativeRunRequest(
        /** 可选客户端幂等标识；留空时由服务端自动生成。 */
        @Size(max = 64) String requestId
) {
}
