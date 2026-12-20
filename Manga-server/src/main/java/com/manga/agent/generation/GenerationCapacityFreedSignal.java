package com.manga.agent.generation;

/**
 * 媒体生成作业进入终态释放供应商并发槽位后发布的进程内唤醒信号。
 *
 * @param provider 释放并发槽位的媒体供应商标识
 */
public record GenerationCapacityFreedSignal(GenerationProviderKey provider) {
}
