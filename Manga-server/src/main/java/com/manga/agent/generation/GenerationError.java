package com.manga.agent.generation;
import com.manga.common.api.ResponseCode;
import lombok.RequiredArgsConstructor;
/** 生成链路公开错误及安全描述。 */
@RequiredArgsConstructor
public enum GenerationError implements ResponseCode {
    /** 非法生成参数或缺少模型配置。 */ INVALID("GENERATION_INVALID", "生成参数不合法，或供应商和模型尚未配置"),
    /** 所选模型未提供参考图入口。 */ REFERENCES_UNSUPPORTED("GENERATION_REFERENCES_UNSUPPORTED", "请选择支持参考图的图片模型"),
    /** 文件输入在开始请求前无法读取或超过大小限制。 */ REFERENCE_UNAVAILABLE("GENERATION_REFERENCE_UNAVAILABLE", "参考图无法读取或文件总大小超限"),
    /** 无权限访问。 */ NOT_FOUND("GENERATION_NOT_FOUND", "生成作业不存在或无权访问"),
    /** 状态竞争。 */ STATE("GENERATION_STATE_CONFLICT", "作业状态已变化，请刷新后重试"),
    /** 供应商明确拒绝。 */ REJECTED("GENERATION_REJECTED", "供应商拒绝生成请求，请检查模型、权限和参数"),
    /** 认证失效。 */ AUTHENTICATION("GENERATION_AUTHENTICATION", "生成供应商配置不可用或认证失败"),
    /** 限流，不做隐式重新扣费提交。 */ RATE_LIMIT("GENERATION_RATE_LIMIT", "供应商限流，请稍后发起新的生成请求"),
    /** 未能建立连接，尚未发出生成请求。 */ CONNECTION_FAILED("GENERATION_CONNECTION_FAILED", "未能连接图片服务，请检查后端网络和代理配置"),
    /** 供应商可能已受理，不自动重发。 */ SUBMISSION_UNKNOWN("GENERATION_SUBMISSION_UNKNOWN", "无法确认供应商是否已受理，请先核对订单，系统不会重复提交"),
    /** 读取失败允许退避。 */ TRANSIENT("GENERATION_TRANSIENT", "供应商暂时不可访问，正在退避重试"),
    /** 平台数据库锁冲突时重试当前阶段。 */ DATABASE_BUSY("GENERATION_DATABASE_BUSY", "任务状态暂时无法写入，正在等待重试"),
    /** 供应商终态失败。 */ FAILED("GENERATION_FAILED", "供应商生成失败，未保存媒体产物"),
    /** 结果格式错误。 */ PROTOCOL("GENERATION_PROTOCOL", "供应商返回的任务或媒体结果不符合协议"),
    /** 产物下载链接已失效，无法继续转存。 */ RESULT_EXPIRED("GENERATION_RESULT_EXPIRED", "供应商返回的媒体链接已失效，无法完成下载，请重新发起生成"),
    /** 保存失败允许仅重试转存。 */ STORAGE("GENERATION_STORAGE", "媒体转存未完成，将重试转存，不会重新提交生成"),
    /** 超过治理期限。 */ TIMEOUT("GENERATION_TIMEOUT", "生成作业超时，请重试"),
    /** 回调验证失败。 */ CALLBACK("GENERATION_CALLBACK_INVALID", "生成回调签名、时间戳或内容无效");
    /** 稳定错误编码。 */ private final String code;
    /** 对用户安全的提示。 */ private final String message;
    /** 返回错误编码。 */ public String code() { return code; }
    /** 返回默认提示。 */ public String message() { return message; }
}
