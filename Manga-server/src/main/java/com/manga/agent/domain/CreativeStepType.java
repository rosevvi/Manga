package com.manga.agent.domain;

/**
 * 定义可由执行器注册表路由的稳定 Step 类型。
 */
public enum CreativeStepType {

    /** Run 的根工作流；阶段一由 Fake 执行器完成端到端验证。 */
    ROOT_WORKFLOW,

    /** 由数据库依赖解析器完成，不分配 Harness 或执行线程。 */
    JOIN,

    /** 使用已冻结 Blueprint 执行一次受控 AgentScope 调用。 */
    AGENT_INVOCATION,

    /** 精确使用用户已提交的媒体参数创建提案，无需模型推理。 */
    VIDEO_PROPOSAL,
    /** 从项目资产图片项读取设置并创建提案。 */
    ASSET_IMAGE_PROPOSAL,
    /** 使用页面冻结的镜头生图参数创建提案。 */
    SHOT_IMAGE_PROPOSAL,
    /** 异步调用导演模型拆场并在事务围栏内原子落库 V2 场次、对白与三态分镜。 */
    AUTO_DIRECT_CHAPTER;

    /** 标识审批或作业完成时可直接恢复的服务端媒体步骤。 */
    public boolean usesManualMediaProposal() {
        return this == VIDEO_PROPOSAL || this == ASSET_IMAGE_PROPOSAL || this == SHOT_IMAGE_PROPOSAL;
    }
}
