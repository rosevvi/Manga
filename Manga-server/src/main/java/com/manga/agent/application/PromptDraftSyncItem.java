package com.manga.agent.application;

import com.manga.agent.prompt.PromptDraftService;

/**
 * 表示一个已提交至异步提示词草稿线程池、正在同步等待完成的单轮子任务条目。
 *
 * @param <T> 业务目标标识类型（如资产主键或章节主键）
 * @param target 业务目标标识
 * @param accepted 提交子任务时返回的初始运行结果
 */
public record PromptDraftSyncItem<T>(
        T target,
        PromptDraftService.Result accepted
) {
}
