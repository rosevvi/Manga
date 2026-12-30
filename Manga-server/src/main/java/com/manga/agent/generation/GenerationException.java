package com.manga.agent.generation;

import io.netty.handler.proxy.ProxyConnectException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.nio.channels.UnresolvedAddressException;

/** 供应商适配层抛出归类后的脱敏异常，可携带已清洗的失败原因供前端直接展示。 */
public class GenerationException extends RuntimeException {
    /** 错误分类。 */ private final GenerationError error;
    /** 脱敏后的具体失败原因，可为空。 */ private final String detail;
    /** 仅保存错误分类，展示时使用默认提示。 */
    public GenerationException(GenerationError error) { this(error, null); }
    /** 保存错误分类和面向用户的脱敏失败说明。 */
    public GenerationException(GenerationError error, String detail) {
        super(detail == null || detail.isBlank() ? error.message() : GenerationErrorFormatter.truncate(detail));
        this.error = error;
        this.detail = detail == null || detail.isBlank() ? null : GenerationErrorFormatter.truncate(detail);
    }
    /** 只有建连前的明确失败可以直接结束。读超时、连接中断等仍有可能已经提交。 */
    static GenerationException submissionFailure(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof UnknownHostException || cause instanceof UnresolvedAddressException) {
                return new GenerationException(GenerationError.CONNECTION_FAILED, "无法解析图片服务或代理地址，请检查后端网络和代理配置");
            }
            if (cause instanceof ProxyConnectException) {
                return new GenerationException(GenerationError.CONNECTION_FAILED, "后端无法通过代理连接图片服务，请检查代理地址、端口和认证");
            }
            if (cause instanceof ConnectException || cause instanceof NoRouteToHostException) {
                return new GenerationException(GenerationError.CONNECTION_FAILED);
            }
        }
        return new GenerationException(GenerationError.SUBMISSION_UNKNOWN, GenerationErrorFormatter.fromThrowable(failure));
    }
    /** 获取安全分类。 */ public GenerationError error() { return error; }
    /** 返回脱敏后的可读失败原因。 */ public String displayMessage() { return detail == null ? error.message() : detail; }
}
