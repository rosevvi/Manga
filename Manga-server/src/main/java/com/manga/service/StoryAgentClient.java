package com.manga.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.agent.profile.AgentProfilePolicySupport;
import com.manga.agent.profile.AgentProfileResponseCode;
import com.manga.agent.profile.AgentProfileSource;
import com.manga.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/** 剧本任务只进行一轮结构化文本生成，解析阶段按模型配置考据公开背景。 */
@Service
@RequiredArgsConstructor
public class StoryAgentClient {
    private static final double ANALYSIS_TEMPERATURE = 0.1;
    private static final double WRITING_TEMPERATURE = 0.3;

    private final AgentProfileSource profiles;
    private final AiProviderConfigService configs;
    private final ProjectModelClient client;

    public StoryAgentRequest prepare(AgentProfileKey key, long userId) {
        if (!key.isStoryAgent()) throw new BusinessException(AgentProfileResponseCode.UNAVAILABLE);
        var profile = profiles.require(key);
        var config = configs.resolveForAgent(userId, key)
                .orElseThrow(() -> new BusinessException(AgentProfileResponseCode.MODEL_UNAVAILABLE));
        if (profile.executionPolicy() != null) {
            AgentProfilePolicySupport.requireModel(profile.executionPolicy().model(), config.providerType(), config.defaultModel());
        }
        return new StoryAgentRequest(profile, config);
    }

    public JsonNode complete(StoryAgentRequest request, String input) {
        return complete(request, input, false);
    }

    public JsonNode complete(StoryAgentRequest request, String input, boolean research) {
        return complete(request, input, research, request.profile.systemPrompt());
    }

    JsonNode complete(StoryAgentRequest request, String input, boolean research, String systemPrompt) {
        var messages = List.of(Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", input));
        double temperature = request.profile.key() == AgentProfileKey.STORY_ANALYST
                ? ANALYSIS_TEMPERATURE : WRITING_TEMPERATURE;
        return client.complete(request.config, messages, temperature, research && request.allowsResearch(), request.thoughts, request.output);
    }
}
