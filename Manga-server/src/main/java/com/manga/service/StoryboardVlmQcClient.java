package com.manga.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.enums.QcDimension;
import com.manga.common.enums.QcRollbackStage;
import com.manga.common.enums.QcTargetType;
import com.manga.common.enums.QcVerdict;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.dto.directing.StoryboardDirectingModels.QcEventCheckItem;
import com.manga.dto.directing.StoryboardDirectingModels.QcIssueItem;
import com.manga.dto.directing.StoryboardDirectingModels.SampledFramePoint;
import com.manga.dto.directing.StoryboardDirectingModels.ShotContinuityState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotRequiredEvent;
import com.manga.entity.StoryboardScene;
import com.manga.entity.StoryboardShot;
import com.manga.integration.ai.AiProviderProxySettings;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.integration.http.ExternalProxySettings;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 多模态 VLM 辅助质检客户端：
 * 基于用户已配置的 OpenAI 兼容多模态聊天端点发送关键帧/加密采样帧与结构化验收契约，
 * 强制要求输出合法 JSON 判定；遇到低置信度、遮挡或协议异常时转入人工复核，绝不伪造通过。
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class StoryboardVlmQcClient {

    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;
    private static final String SYSTEM_PROMPT = """
            你是漫剧工业管线的视觉质量控制审查员（VLM QC Reviewer）。
            请严格对照导演卡、构图红线（mustShow）、动作禁令（constraints）与关键事件（requiredEvents）逐帧核查提供的图片。
            铁律：
            1. 任何 hardGate=true 的关键事件若未在指定时间窗发生、主体错误、道具丢失/换手、或听者错误开口，必须判为 REJECT。
            2. 若画面被严重遮挡、采样帧不足以确认瞬间动作或信心低于 0.75，必须将 verdict 设为 NEEDS_HUMAN_REVIEW，禁止盲目放行 PASS。
            3. 严禁输出 Markdown 解释，仅输出单个合法 JSON 对象，结构如下：
            {
              "verdict": "PASS | REJECT | NEEDS_HUMAN_REVIEW",
              "confidence": 0.0~1.0,
              "firstFailureMs": null 或整数毫秒,
              "recommendedRollbackStage": "S0_ASSET | S1_SCENE_DIRECTING | S2_SHOT_SPEC | S3_KEYFRAME | S4_ACTION_OR_MODEL | S5_AUDIO_TIMING | null",
              "summary": "中文简明核查结论与静音叙事观察",
              "eventChecks": [
                {"event":"...", "windowStartMs":0, "windowEndMs":1000, "hardGate":true, "passed":true, "observedAtMs":800, "evidence":"画面证据"}
              ],
              "issues": [
                {"dimension":"NARRATIVE_INTENT|KEYFRAME_COMPOSITION|MOTION_PROCESS|IDENTITY_CONTINUITY|AUDIO_VISUAL", "timestampMs":800, "severity":"ERROR|WARN", "evidence":"...", "impact":"...", "recommendedRollbackStage":"S4_ACTION_OR_MODEL"}
              ]
            }
            """;

    private final ExternalHttpClientFactory httpClientFactory;
    private final ObjectMapper objectMapper;

    /**
     * 调用多模态 VLM 模型对关键帧或视频采样帧执行结构化质检分析。
     *
     * @param config 已解密的用户模型配置（支持 OpenAI / OpenAI 兼容 / APIMart / NewAPI 等聊天接口）
     * @param scene 所属导演场次（可为空）
     * @param shot 目标镜头
     * @param state 镜头连续性与必检事件契约
     * @param targetType 审核对象类型（FRAME / TAKE）
     * @param resolvedFrames 已解析为可访问 URL 或 Data URI 的采样帧列表
     * @return 解析后的结构化 VLM 审查结果
     */
    public VlmInspectionResult inspect(
            ResolvedAiProviderConfig config,
            StoryboardScene scene,
            StoryboardShot shot,
            ShotContinuityState state,
            QcTargetType targetType,
            List<SampledFramePoint> resolvedFrames) {
        if (config == null || !StringUtils.hasText(config.baseUrl()) || !StringUtils.hasText(config.defaultModel())) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_VLM_UNAVAILABLE, HttpStatus.BAD_REQUEST);
        }
        String endpointBase = normalizeChatBaseUrl(config.baseUrl());
        Duration timeout = config.callTimeout() == null ? Duration.ofSeconds(60) : config.callTimeout().duration();
        ExternalProxySettings proxy = config.proxyHost() != null && config.proxyPort() != null
                ? new AiProviderProxySettings(config.proxyType(), config.proxyHost(), config.proxyPort(),
                config.proxyUsername(), config.proxyPassword()).toExternalProxySettings()
                : null;

        Map<String, Object> requestBody = buildPayload(config.defaultModel(), scene, shot, state, targetType, resolvedFrames);
        WebClient client = httpClientFactory.createBoundedWebClient(endpointBase, proxy, timeout, MAX_RESPONSE_BYTES);
        try {
            String rawResponse = client.post()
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
            return parseResponse(config.defaultModel(), rawResponse);
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            log.warn("VLM QC inspection failed model={} shotId={} cause={}",
                    config.defaultModel(), shot.getId(), exception.getClass().getSimpleName());
            throw new BusinessException(ProjectResponseCode.STORYBOARD_VLM_UNAVAILABLE,
                    "VLM 辅助质检调用失败：" + exception.getMessage(), HttpStatus.BAD_GATEWAY);
        }
    }

    /** 构造 OpenAI 兼容多模态 chat/completions 请求体。 */
    private Map<String, Object> buildPayload(
            String model,
            StoryboardScene scene,
            StoryboardShot shot,
            ShotContinuityState state,
            QcTargetType targetType,
            List<SampledFramePoint> frames) {
        List<Map<String, Object>> userContent = new ArrayList<>();
        userContent.add(Map.of("type", "text", "text", buildUserRubricText(scene, shot, state, targetType, frames)));
        for (SampledFramePoint frame : frames) {
            if (!StringUtils.hasText(frame.imageUrl())) {
                continue;
            }
            userContent.add(Map.of("type", "text", "text",
                    "采样帧 t=" + frame.timestampMs() + "ms（原因：" + frame.reason()
                            + (StringUtils.hasText(frame.relatedEvent()) ? " / " + frame.relatedEvent() : "") + "）"));
            userContent.add(Map.of("type", "image_url", "image_url", Map.of("url", frame.imageUrl(), "detail", "low")));
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", model);
        payload.put("temperature", 0.1);
        payload.put("messages", List.of(
                Map.of("role", "system", "content", SYSTEM_PROMPT),
                Map.of("role", "user", "content", userContent)));
        return payload;
    }

    /** 组装发送给 VLM 的结构化审片标准文本。 */
    private String buildUserRubricText(
            StoryboardScene scene,
            StoryboardShot shot,
            ShotContinuityState state,
            QcTargetType targetType,
            List<SampledFramePoint> frames) {
        StringBuilder sb = new StringBuilder();
        sb.append("审核对象：").append(targetType == QcTargetType.FRAME ? "分镜关键帧" : "分镜候选视频采样序列").append('\n');
        if (scene != null) {
            sb.append("场次冲突：").append(nullSafe(scene.getCoreConflict())).append('\n');
            sb.append("空间轴线与光照：").append(nullSafe(scene.getSpatialAxis())).append(" / ")
                    .append(nullSafe(scene.getLightingDirection())).append('\n');
        }
        sb.append("镜头编号与叙事目的：").append(nullSafe(shot.getShotNumber())).append(" - ").append(nullSafe(shot.getPurpose())).append('\n');
        sb.append("景别与运镜：").append(nullSafe(shot.getShotType())).append(" / ").append(nullSafe(shot.getCameraMovement())).append('\n');
        sb.append("三态期望：起势=").append(nullSafe(shot.getStartState()))
                .append("；核心变化=").append(nullSafe(shot.getCoreChange()))
                .append("；停驻=").append(nullSafe(shot.getEndState())).append('\n');
        if (state != null) {
            if (state.mustShow() != null && !state.mustShow().isEmpty()) {
                sb.append("构图必露元素 mustShow：").append(String.join("、", state.mustShow())).append('\n');
            }
            if (state.constraints() != null && !state.constraints().isEmpty()) {
                sb.append("硬性禁令 constraints：").append(String.join("；", state.constraints())).append('\n');
            }
            if (state.trigger() != null && Boolean.FALSE.equals(state.trigger().speakerVisible())) {
                sb.append("特别注意：画外对白延续（speakerVisible=false），画面中听者全程必须闭口！\n");
            }
            if (state.requiredEvents() != null && !state.requiredEvents().isEmpty()) {
                sb.append("待逐条核查的关键事件 requiredEvents：\n");
                for (ShotRequiredEvent ev : state.requiredEvents()) {
                    sb.append("- [").append(Boolean.TRUE.equals(ev.hardGate()) ? "HARD_GATE" : "SOFT").append("] ")
                            .append(ev.event()).append("（窗口 ")
                            .append(ev.startMs()).append("–").append(ev.endMs()).append("ms）\n");
                }
            }
        }
        sb.append("共提供 ").append(frames.stream().filter(f -> StringUtils.hasText(f.imageUrl())).count()).append(" 张帧图。");
        return sb.toString();
    }

    /** 严格解析 VLM 返回的 JSON；结构异常时优雅降级为转人工复核。 */
    VlmInspectionResult parseResponse(String modelName, String rawResponse) {
        if (!StringUtils.hasText(rawResponse)) {
            return fallbackNeedsHuman(modelName, "VLM 返回空响应，已自动转入人工复核");
        }
        try {
            JsonNode root = objectMapper.readTree(rawResponse);
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            String cleaned = stripCodeFence(content);
            if (!StringUtils.hasText(cleaned)) {
                return fallbackNeedsHuman(modelName, "VLM 未返回结构化审核正文，已转入人工复核");
            }
            JsonNode parsed = objectMapper.readTree(cleaned);
            QcVerdict verdict = parseVerdict(parsed.path("verdict").asText("NEEDS_HUMAN_REVIEW"));
            double confidence = clampConfidence(parsed.path("confidence").asDouble(0.5));
            Integer firstFailureMs = parsed.path("firstFailureMs").isIntegralNumber()
                    ? parsed.path("firstFailureMs").asInt() : null;
            QcRollbackStage rollbackStage = parseRollbackStage(parsed.path("recommendedRollbackStage").asText(null));
            String summary = parsed.path("summary").asText("VLM 已完成初筛");

            List<QcEventCheckItem> eventChecks = new ArrayList<>();
            JsonNode checksNode = parsed.path("eventChecks");
            if (checksNode.isArray()) {
                for (JsonNode item : checksNode) {
                    eventChecks.add(new QcEventCheckItem(
                            item.path("event").asText(""),
                            item.path("windowStartMs").isIntegralNumber() ? item.path("windowStartMs").asInt() : null,
                            item.path("windowEndMs").isIntegralNumber() ? item.path("windowEndMs").asInt() : null,
                            item.path("hardGate").asBoolean(false),
                            item.path("passed").isBoolean() ? item.path("passed").asBoolean() : null,
                            item.path("observedAtMs").isIntegralNumber() ? item.path("observedAtMs").asInt() : null,
                            item.path("evidence").asText(null),
                            null));
                }
            }

            List<QcIssueItem> issues = new ArrayList<>();
            JsonNode issuesNode = parsed.path("issues");
            if (issuesNode.isArray()) {
                for (JsonNode item : issuesNode) {
                    QcDimension dimension = parseDimension(item.path("dimension").asText("MOTION_PROCESS"));
                    QcRollbackStage itemStage = parseRollbackStage(item.path("recommendedRollbackStage").asText(null));
                    issues.add(new QcIssueItem(
                            dimension,
                            item.path("timestampMs").isIntegralNumber() ? item.path("timestampMs").asInt() : firstFailureMs,
                            item.path("severity").asText("WARN").toUpperCase(Locale.ROOT),
                            item.path("evidence").asText(""),
                            item.path("impact").asText(""),
                            itemStage != null ? itemStage : dimension.getDefaultRollbackStage()));
                }
            }
            return new VlmInspectionResult(modelName, verdict, confidence, firstFailureMs,
                    rollbackStage, summary, eventChecks, issues);
        } catch (Exception exception) {
            log.warn("Failed to parse VLM JSON output model={} cause={}", modelName, exception.getClass().getSimpleName());
            return fallbackNeedsHuman(modelName, "VLM 输出未严格满足 JSON 契约，已安全转入人工复核");
        }
    }

    private static VlmInspectionResult fallbackNeedsHuman(String modelName, String reason) {
        return new VlmInspectionResult(modelName, QcVerdict.NEEDS_HUMAN_REVIEW, 0.0, null,
                null, reason, List.of(), List.of());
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

    private static QcVerdict parseVerdict(String value) {
        if (!StringUtils.hasText(value)) return QcVerdict.NEEDS_HUMAN_REVIEW;
        try {
            return QcVerdict.valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return QcVerdict.NEEDS_HUMAN_REVIEW;
        }
    }

    private static QcDimension parseDimension(String value) {
        if (!StringUtils.hasText(value)) return QcDimension.MOTION_PROCESS;
        try {
            return QcDimension.valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return QcDimension.MOTION_PROCESS;
        }
    }

    private static QcRollbackStage parseRollbackStage(String value) {
        if (!StringUtils.hasText(value) || "null".equalsIgnoreCase(value.strip())) return null;
        try {
            return QcRollbackStage.valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static double clampConfidence(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return 0.5;
        return Math.max(0.0, Math.min(1.0, Math.round(value * 1000.0) / 1000.0));
    }

    private static String nullSafe(String value) {
        return StringUtils.hasText(value) ? value.strip() : "未填写";
    }

    /** VLM 多模态质检单次调用的解析输出。 */
    public record VlmInspectionResult(
            String modelName,
            QcVerdict verdict,
            double confidence,
            Integer firstFailureMs,
            QcRollbackStage recommendedRollbackStage,
            String summary,
            List<QcEventCheckItem> eventChecks,
            List<QcIssueItem> issues
    ) {
    }
}
