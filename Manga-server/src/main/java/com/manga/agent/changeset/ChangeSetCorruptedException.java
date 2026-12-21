package com.manga.agent.changeset;

/**
 * 表示持久化或模型输出 JSON 无法按预期结构序列化或反序列化的数据解析异常。
 */
public class ChangeSetCorruptedException extends IllegalStateException {

    /**
     * 构造数据解析异常。
     *
     * @param message 错误说明
     * @param cause 底层 JSON 处理异常
     */
    public ChangeSetCorruptedException(String message, Throwable cause) {
        super(message, cause);
    }
}
