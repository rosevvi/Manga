package com.manga.service;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.profile.AgentModelPolicy;
import com.manga.agent.profile.AgentModelSelection;
import com.manga.agent.profile.AgentProfileDefinition;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.agent.profile.AgentProfileSource;
import com.manga.common.enums.AiProviderType;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ResolvedAiProviderConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class StoryAgentClientTests {
    private final AgentProfileSource profiles = mock(AgentProfileSource.class);
    private final AiProviderConfigService configs = mock(AiProviderConfigService.class);
    private final ProjectModelClient models = mock(ProjectModelClient.class);
    private final StoryAgentClient client = new StoryAgentClient(profiles, configs, models);
    private final ResolvedAiProviderConfig config = new ResolvedAiProviderConfig(4L, AiProviderType.OPENAI,
            "https://example.invalid", "test-model", null, null, null, null, null, null);

    @Test
    void usesThePublishedPromptAndModelShownAtTheStartOfTheStage() {
        publish(AgentProfileKey.SCREENWRITER, Set.of("test-model"));
        when(configs.resolveForAgent(7L, AgentProfileKey.SCREENWRITER)).thenReturn(Optional.of(config));
        var request = client.prepare(AgentProfileKey.SCREENWRITER, 7L);
        assertThat(request.model()).isEqualTo("test-model");
        assertThat(request.profileVersion()).isEqualTo(3L);
        var messages = List.of(Map.of("role", "system", "content", "改编本章"),
                Map.of("role", "user", "content", "输入材料"));
        var response = JsonNodeFactory.instance.objectNode().put("synopsis", "本章");
        when(models.complete(config, messages, 0.3, false, null, null)).thenReturn(response);
        assertThat(client.complete(request, "输入材料")).isSameAs(response);
        verify(profiles).require(AgentProfileKey.SCREENWRITER);
        verify(configs).resolveForAgent(7L, AgentProfileKey.SCREENWRITER);
    }

    @Test
    void rejectsDisallowedModelsAndNonStoryRolesBeforeSendingTheChapter() {
        publish(AgentProfileKey.STORY_ANALYST, Set.of("another-model"));
        when(configs.resolveForAgent(7L, AgentProfileKey.STORY_ANALYST)).thenReturn(Optional.of(config));
        assertThatThrownBy(() -> client.prepare(AgentProfileKey.STORY_ANALYST, 7L)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> client.prepare(AgentProfileKey.MANGA_DIRECTOR, 7L)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(models);
    }

    @ParameterizedTest
    @CsvSource({
            "AGNES,      https://example.invalid,              https://example.invalid/v1",
            "AGNES,      https://example.invalid/proxy/v1/,    https://example.invalid/proxy/v1",
            "DASHSCOPE,  https://example.invalid,              https://example.invalid/compatible-mode/v1",
            "VOLCENGINE, https://example.invalid,              https://example.invalid/api/v3",
            "MINIMAX,    https://example.invalid/proxy/v2/,    https://example.invalid/proxy/v1",
            "CUSTOM,     https://example.invalid/v7,           https://example.invalid/v7",
            "OPENAI,     https://example.invalid/v1/chat/completions, https://example.invalid/v1"
    })
    void routesStoryRequestsToTheConfiguredChatEndpoint(AiProviderType provider, String address, String expected) {
        assertThat(ProjectModelClient.normalizeChatBaseUrl(provider, address)).isEqualTo(expected);
    }

    private void publish(AgentProfileKey key, Set<String> allowedModels) {
        var definition = new AgentProfileDefinition(1, key, "剧本", "剧本处理", "改编本章", Set.of(),
                AgentPermissionPolicy.READ_ONLY, 1,
                new AgentModelPolicy(AgentModelSelection.USER_DEFAULT, Set.of(AiProviderType.OPENAI), allowedModels));
        when(profiles.require(key)).thenReturn(definition.profile(key.code(), 3L));
    }
}
