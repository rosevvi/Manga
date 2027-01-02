package com.manga.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Consumer;

import static com.manga.service.ProjectModelClient.unavailable;

/** 仅消费供应商公开返回的分析字段，结构化正文单独解析。每个请求独立累积。 */
@Slf4j
@RequiredArgsConstructor
final class ProjectModelOutput {
    private static final long FLUSH_INTERVAL = Duration.ofSeconds(3).toNanos();
    private final ObjectMapper json;
    private final Consumer<String> thoughts;
    private final int maxBytes;
    private final StringBuilder content = new StringBuilder();
    private final StringBuilder analysis = new StringBuilder();
    private int bytes;
    private long lastFlush = System.nanoTime();
    private boolean streaming;
    private boolean finished;
    private boolean hasAnalysis;

    boolean started() {
        return hasAnalysis || !content.isEmpty() || finished;
    }

    void accept(String chunk) {
        if (chunk.isBlank() || "[DONE]".equals(chunk.strip())) return;
        JsonNode packet;
        try {
            packet = json.readTree(chunk);
        } catch (JsonProcessingException error) {
            throw unavailable("模型服务响应格式异常，未收到完整的 JSON 数据");
        }
        if (packet.hasNonNull("error")) throw unavailable("模型服务返回错误，请检查模型配置或服务状态");
        var choice = packet.path("choices").path(0);
        if (choice.isMissingNode()) return;
        streaming |= choice.has("delta");
        var message = choice.has("delta") ? choice.path("delta") : choice.path("message");
        var reasoning = message.path("reasoning_content");
        if (!reasoning.isTextual()) reasoning = message.path("reasoning");
        if (reasoning.isTextual()) append(analysis, reasoning);
        else for (var part : message.path("reasoning_details")) append(analysis, part.path("text"));
        if (!analysis.isEmpty()) {
            hasAnalysis = true;
            if (System.nanoTime() - lastFlush >= FLUSH_INTERVAL) flushThoughts();
        }
        append(content, message.path("content"));
        String reason = choice.path("finish_reason").asText("");
        if (!reason.isBlank()) finished = true;
        switch (reason) {
            case "length", "max_tokens" -> throw unavailable("模型输出达到长度或上下文上限，结果已截断，请提高输出上限或缩短输入");
            case "content_filter" -> throw unavailable("模型服务拦截了本次内容，请调整输入");
            case "insufficient_system_resource", "error" -> throw unavailable("模型服务中断了生成，请稍后重试");
        }
    }

    private void append(StringBuilder target, JsonNode part) {
        if (!part.isTextual()) return;
        String value = part.textValue();
        bytes += value.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > maxBytes) throw unavailable("模型响应超过接收大小限制");
        target.append(value);
    }

    void flushThoughts() {
        if (analysis.isEmpty()) return;
        try {
            if (thoughts != null) thoughts.accept(analysis.toString());
        } catch (RuntimeException error) {
            // 辅助展示写入失败不得重放已付费的模型请求。
            log.warn("Model analysis could not be saved cause={}", error.getClass().getSimpleName());
        }
        analysis.setLength(0);
        lastFlush = System.nanoTime();
    }

    /** 即使 JSON 无法解析或生成被截断，也保留已经收到的正文。 */
    void saveAnswer(Consumer<String> sink) {
        if (sink == null || content.isEmpty()) return;
        try {
            sink.accept(content.toString());
        } catch (RuntimeException error) {
            log.warn("Model output could not be saved cause={}", error.getClass().getSimpleName());
        }
    }

    JsonNode result() {
        if (streaming && !finished) throw unavailable("模型响应流提前结束，未收到完整结果，请重试当前任务");
        String answer = content.toString().strip();
        if (answer.isEmpty()) throw unavailable("模型未返回正文，请检查模型配置后重试");
        int start = answer.indexOf('{');
        int end = answer.lastIndexOf('}');
        if (start >= 0 && end > start) {
            try {
                return json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                        .readTree(answer.substring(start, end + 1));
            } catch (JsonProcessingException ignored) {
                // 不把包含业务原文的 Jackson 错误写入日志。
            }
        }
        throw unavailable("模型正文不是完整的 JSON 对象，请检查 Agent 输出格式后重试");
    }
}
