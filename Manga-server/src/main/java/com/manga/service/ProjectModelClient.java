package com.manga.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.integration.ai.AiProviderProxySettings;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.integration.http.ExternalProxySettings;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class ProjectModelClient {
    private final ExternalHttpClientFactory httpClientFactory;
    private final ObjectMapper objectMapper;

    public JsonNode complete(ResolvedAiProviderConfig config, List<?> messages, double temperature) {
        var requestBody = Map.of("model", config.defaultModel(), "temperature", temperature, "messages", messages);
        String endpointBase = normalizeChatBaseUrl(config.baseUrl());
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

    private static String normalizeChatBaseUrl(String baseUrl) {
        String trimmed = baseUrl.strip().replaceAll("/+$", "");
        if (trimmed.endsWith("/chat/completions")) {
            return trimmed.substring(0, trimmed.length() - "/chat/completions".length());
        }
        if (trimmed.matches(".*/v[0-9]+$")) {
            return trimmed;
        }
        return trimmed + "/v1";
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
