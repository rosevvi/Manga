package com.manga.service;

import com.manga.agent.profile.AgentProfile;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.common.enums.ModelWebSearchMode;
import com.manga.agent.profile.AgentProfileKey;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

import java.util.function.Consumer;

/** 在一次调用中固定发布版本和模型。解密后的配置仅供调用线程使用，不进入工作流记录。 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class StoryAgentRequest {
    final AgentProfile profile;
    final ResolvedAiProviderConfig config;
    Consumer<String> thoughts;
    Consumer<String> output;

    public String model() {
        return config.defaultModel();
    }

    public boolean allowsResearch() {
        return profile.key() == AgentProfileKey.STORY_ANALYST
                && ModelWebSearchMode.resolve(config.webSearchMode()) != ModelWebSearchMode.DISABLED;
    }

    public long profileVersion() {
        return profile.version();
    }
}
