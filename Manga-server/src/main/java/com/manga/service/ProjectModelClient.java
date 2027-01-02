package com.manga.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.model.AgentChatParameters;
import com.manga.common.constant.AiProviderConstants;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.ModelCallTimeout;
import com.manga.common.enums.ModelWebSearchMode;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.integration.ai.AiProviderProxySettings;
import com.manga.integration.ai.MiniMaxEndpoint;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.integration.http.ExternalProxySettings;
import io.netty.handler.timeout.ReadTimeoutException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.PrematureCloseException;

import java.net.SocketException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

@Slf4j
@Component
@RequiredArgsConstructor
public class ProjectModelClient {
    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private final ExternalHttpClientFactory httpClientFactory;
    private final ObjectMapper objectMapper;
    private final AgentChatParameters parameters;

    public JsonNode complete(ResolvedAiProviderConfig config, List<?> messages, double temperature,
                             boolean research, Consumer<String> thoughts) {
        return complete(config, messages, temperature, research, thoughts, null);
    }

    public JsonNode complete(ResolvedAiProviderConfig config, List<?> messages, double temperature,
                             boolean research, Consumer<String> thoughts, Consumer<String> answer) {
        var requestBody = parameters.resolve(config.providerType(), research ? config.webSearchMode() : ModelWebSearchMode.DISABLED);
        requestBody.put("model", config.defaultModel());
        requestBody.put("temperature", temperature);
        requestBody.put("messages", messages);
        boolean stream = config.providerType() == AiProviderType.DEEPSEEK;
        if (stream) requestBody.put("stream", true);
        String endpointBase = normalizeChatBaseUrl(config.providerType(), config.baseUrl());
        Duration timeout = ModelCallTimeout.resolve(config.callTimeout()).duration();
        ExternalProxySettings proxy = config.proxyHost() != null && config.proxyPort() != null
                ? new AiProviderProxySettings(config.proxyType(), config.proxyHost(), config.proxyPort(),
                config.proxyUsername(), config.proxyPassword()).toExternalProxySettings()
                : null;

        var client = httpClientFactory.createModelClient(endpointBase, proxy, timeout, MAX_RESPONSE_BYTES);
        var response = client.post().uri("/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(stream ? MediaType.TEXT_EVENT_STREAM : MediaType.APPLICATION_JSON)
                .headers(headers -> {
                    if (StringUtils.hasText(config.apiKey())) headers.setBearerAuth(config.apiKey());
                })
                .bodyValue(requestBody)
                .exchangeToFlux(this::chunks);
        if (!timeout.isZero()) {
            response = response.takeUntilOther(Mono.delay(timeout).then(Mono.error(new TimeoutException())));
        }
        // 只有连接中断且未收到任何生成内容时，才允许为当前调用重新连接一次。
        var output = new ProjectModelOutput(objectMapper, thoughts, MAX_RESPONSE_BYTES);
        for (int attempt = 1; ; attempt++) {
            try (var chunks = response.toStream(16)) {
                chunks.forEachOrdered(output::accept);
                return output.result();
            } catch (RuntimeException failure) {
                var cause = NestedExceptionUtils.getMostSpecificCause(failure);
                boolean disconnected = cause instanceof PrematureCloseException || cause instanceof SocketException;
                boolean retry = disconnected && attempt == 1 && !output.started();
                var error = classify(failure, cause, disconnected);
                log.warn("Project model failed provider={} model={} attempt={} retry={} cause={} reason={}",
                        config.providerType(), config.defaultModel(), attempt, retry, cause.getClass().getSimpleName(), error.getMessage());
                if (!retry) throw error;
            } finally {
                output.flushThoughts();
                output.saveAnswer(answer);
            }
        }
    }

    private Flux<String> chunks(ClientResponse response) {
        if (response.statusCode().isError()) return response.createException().flatMapMany(Flux::error);
        var type = response.headers().contentType().orElse(MediaType.APPLICATION_JSON);
        return MediaType.TEXT_EVENT_STREAM.isCompatibleWith(type)
                ? response.bodyToFlux(String.class).takeUntil("[DONE]"::equals)
                : response.bodyToMono(String.class).flux();
    }

    private BusinessException classify(RuntimeException failure, Throwable cause, boolean disconnected) {
        if (failure instanceof BusinessException error) return error;
        if (failure instanceof WebClientResponseException http) {
            return unavailable("模型服务返回 HTTP " + http.getStatusCode().value() + "，请检查模型配置或服务状态");
        }
        if (cause instanceof TimeoutException || cause instanceof ReadTimeoutException)
            return unavailable("模型请求超时，请检查网络或调整模型调用时限");
        if (cause instanceof DataBufferLimitException) return unavailable("模型响应超过接收大小限制");
        if (disconnected) return unavailable("模型服务连接中断，请重试当前任务");
        return unavailable("无法连接模型服务，请检查网络和服务地址");
    }

    static BusinessException unavailable(String reason) {
        return new BusinessException(ProjectResponseCode.MODEL_UNAVAILABLE, reason, HttpStatus.BAD_GATEWAY);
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

}
