package com.manga.agent.profile;

/** Profile 允许的模型选择方式；所有配置仍属于发起 Run 的用户。 */
public enum AgentModelSelection {
    /** 调用使用用户默认模型。 */ USER_DEFAULT,
    /** 调用可显式选择用户模型或使用默认模型。 */ USER_SELECTABLE
}
