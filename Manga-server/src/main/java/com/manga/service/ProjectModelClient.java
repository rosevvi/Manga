package com.manga.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.model.websearch.ModelWebSearchParameterResolver;
import com.manga.common.constant.AiProviderConstants;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.integration.ai.AiProviderProxySettings;
import com.manga.integration.ai.MiniMaxEndpoint;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.integration.http.ExternalProxySettings;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;

@Component
@RequiredArgsConstructor
public class ProjectModelClient {
    private final ExternalHttpClientFactory httpClientFactory;
    private final ObjectMapper objectMapper;
    private final ModelWebSearchParameterResolver webSearch;

    public JsonNode complete(ResolvedAiProviderConfig config, List<?> messages, double temperature) {
        return complete(config, messages, temperature, false);
    }

    public JsonNode complete(ResolvedAiProviderConfig config, List<?> messages, double temperature, boolean research) {
        var requestBody = new HashMap<String, Object>();
        if (research) requestBody.putAll(webSearch.resolveBodyParams(config.providerType(), config.webSearchMode()));
        requestBody.put("model", config.defaultModel());
        requestBody.put("temperature", temperature);
        requestBody.put("messages", messages);
        if (config.providerType() == AiProviderType.MINIMAX) requestBody.put("reasoning_split", true);
        String endpointBase = normalizeChatBaseUrl(config.providerType(), config.baseUrl());
        Duration timeout = config.callTimeout() == null ? Duration.ofMinutes(10) : config.callTimeout().duration();
        if (timeout.isZero() || timeout.isNegative()) timeout = Duration.ofMinutes(15);
        ExternalProxySettings proxy = config.proxyHost() != null && config.proxyPort() != null
                ? new AiProviderProxySettings(config.proxyType(), config.proxyHost(), config.proxyPort(),
                config.proxyUsername(), config.proxyPassword()).toExternalProxySettings()
                : null;

        WebClient client = httpClientFactory.createBoundedWebClient(endpointBase, proxy, timeout, 4 * 1024 * 1024);
        try {
            var response = client.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> {
                        if (StringUtils.hasText(config.apiKey())) {
                            headers.setBearerAuth(config.apiKey());
                        }
                    })
                    .bodyValue(requestBody)
                    .retrieve()
                    .bodyToMono(String.class)
                    .block(timeout);
            var content = objectMapper.readTree(response).path("choices").path(0).path("message").path("content").asText();
            return objectMapper.readTree(stripCodeFence(content));
        } catch (Exception exception) {
            throw new BusinessException(ProjectResponseCode.MODEL_UNAVAILABLE,
                    "模型调用失败或返回的内容无法解析", HttpStatus.BAD_GATEWAY);
        }
    }

    static String normalizeChatBaseUrl(AiProviderType provider, String baseUrl) {
        String trimmed = baseUrl.strip().replaceAll("/+$", "");
        if (trimmed.endsWith("/chat/completions")) {
            return trimmed.substring(0, trimmed.length() - "/chat/completions".length());
        }
        if (provider == AiProviderType.MINIMAX) return MiniMaxEndpoint.v1BaseUrl(trimmed);
        if (trimmed.matches(".*/v[0-9]+$")) {
            return trimmed;
        }
        return trimmed + switch (provider) {
            case DASHSCOPE -> AiProviderConstants.DASHSCOPE_API_ROOT_PATH;
            case VOLCENGINE -> AiProviderConstants.VOLCENGINE_API_ROOT_PATH;
            default -> AiProviderConstants.OPENAI_API_ROOT_PATH;
        };
    }

    private static String stripCodeFence(String text) {
        String s = text == null ? "" : text.strip();
        if (s.startsWith("```")) {
            int firstNewline = s.indexOf('\n');
            if (firstNewline > 0) {
                s = s.substring(firstNewline + 1);
            }
            if (s.endsWith("```")) {
                s = s.substring(0, s.length() - 3);
            }
        }
        int start = s.indexOf('{');
        int end = s.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return s.substring(start, end + 1).strip();
        }
        return s.strip();
    }
}
