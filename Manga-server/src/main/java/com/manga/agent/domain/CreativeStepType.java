package com.manga.agent.domain;

/**
 * 定义可由执行器注册表路由的稳定 Step 类型。
 */
public enum CreativeStepType {

    /** 使用已冻结 Blueprint 执行一次受控 AgentScope 调用。 */
    AGENT_INVOCATION,

    /** 从项目资产图片项读取设置并创建提案。 */
    ASSET_IMAGE_PROPOSAL;

    /** 标识审批或作业完成时可直接恢复的服务端媒体步骤。 */
    public boolean usesManualMediaProposal() {
        return this == ASSET_IMAGE_PROPOSAL;
    }
}
