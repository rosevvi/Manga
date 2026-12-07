package com.manga.agent.generation;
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
    /** 获取安全分类。 */ public GenerationError error() { return error; }
    /** 返回脱敏后的可读失败原因。 */ public String displayMessage() { return detail == null ? error.message() : detail; }
}
