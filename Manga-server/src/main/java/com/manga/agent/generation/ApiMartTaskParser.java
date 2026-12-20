package com.manga.agent.generation;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;

import java.net.URI;
import java.util.Locale;

/** 解析 APIMart 统一的异步任务提交、状态查询与文件上传响应。 */
@Slf4j
public final class ApiMartTaskParser {

    /** 截断未知状态日志的最大字符数。 */
    private static final int MAX_LOG_STATUS_LENGTH = 32;
    /** HTTP/业务成功状态码。 */
    private static final int SUCCESS_CODE = 200;

    private ApiMartTaskParser() {
    }

    /** 从提交响应中提取并校验 task_id；若包含错误或缺少合法 ID 则抛出 SUBMISSION_UNKNOWN。 */
    public static String extractSubmittedTaskId(JsonNode response, String mediaLabel) {
        if (response == null || response.isNull()) {
            throw new GenerationException(GenerationError.SUBMISSION_UNKNOWN,
                    "APIMart 未返回" + mediaLabel + "提交响应");
        }
        checkEnvelopeError(response, GenerationError.SUBMISSION_UNKNOWN, "APIMart " + mediaLabel + "提交失败");
        JsonNode data = response.path("data");
        String taskId = null;
        if (data.isArray() && !data.isEmpty()) {
            taskId = textOrNull(data.get(0).path("task_id"));
            if (taskId == null) {
                taskId = textOrNull(data.get(0).path("id"));
            }
        } else if (data.isObject()) {
            taskId = textOrNull(data.path("task_id"));
            if (taskId == null) {
                taskId = textOrNull(data.path("id"));
            }
        }
        if (taskId == null) {
            taskId = textOrNull(response.path("task_id"));
        }
        if (taskId == null || !ApiMartConstants.TASK_ID_PATTERN.matcher(taskId).matches()) {
            String detail = GenerationErrorFormatter.fromProviderPayload(
                    "APIMart 未返回有效的" + mediaLabel + "任务标识（task_id）",
                    extractMessage(response),
                    response.path("error"));
            throw new GenerationException(GenerationError.SUBMISSION_UNKNOWN, detail);
        }
        return taskId;
    }

    /** 从 GET /v1/tasks/{task_id} 响应构建平台统一作业状态快照（同时支持图片与视频任务）。 */
    public static GenerationSnapshot parseTaskSnapshot(
            JsonNode response,
            GenerationJobStatus current,
            boolean video,
            String mediaLabel) {
        if (response == null || response.isNull()) {
            throw new GenerationException(GenerationError.TRANSIENT,
                    "APIMart 任务查询返回空响应");
        }
        checkEnvelopeError(response, GenerationError.TRANSIENT, "APIMart " + mediaLabel + "任务查询失败");
        JsonNode payload = response.path("data").isObject() ? response.path("data") : response;
        String rawStatus = textOrNull(payload.path("status"));
        String normalizedStatus = rawStatus == null ? "" : rawStatus.toLowerCase(Locale.ROOT);
        Integer progress = extractProgress(payload);
        return switch (normalizedStatus) {
            case ApiMartConstants.STATUS_PENDING,
                 ApiMartConstants.STATUS_SUBMITTED,
                 ApiMartConstants.STATUS_QUEUED -> new GenerationSnapshot(
                    current == GenerationJobStatus.RUNNING ? current : GenerationJobStatus.SUBMITTED,
                    progress, null, null);
            case ApiMartConstants.STATUS_PROCESSING,
                 ApiMartConstants.STATUS_RUNNING -> new GenerationSnapshot(
                    GenerationJobStatus.RUNNING, progress, null, null);
            case ApiMartConstants.STATUS_COMPLETED,
                 ApiMartConstants.STATUS_SUCCEEDED -> {
                String resultUrl = extractResultMediaUrl(payload.path("result"), video);
                URI validated = validateHttpUrl(resultUrl, GenerationError.PROTOCOL,
                        "APIMart " + mediaLabel + "结果地址无效");
                yield new GenerationSnapshot(GenerationJobStatus.MATERIALIZING, progress, null, null,
                        validated.toString());
            }
            case ApiMartConstants.STATUS_FAILED -> {
                String detail = GenerationErrorFormatter.fromProviderPayload(
                        "APIMart " + mediaLabel + "生成失败",
                        extractMessage(payload),
                        payload.path("error"));
                yield new GenerationSnapshot(GenerationJobStatus.FAILED, progress, null,
                        GenerationError.FAILED, null, detail);
            }
            case ApiMartConstants.STATUS_CANCELLED,
                 ApiMartConstants.STATUS_CANCELED -> new GenerationSnapshot(
                    GenerationJobStatus.CANCELLED, progress, null, null);
            default -> {
                String safe = safeStatus(rawStatus);
                log.warn("APIMart task returned unknown status={} media={}", safe, mediaLabel);
                throw new GenerationException(GenerationError.PROTOCOL,
                        "APIMart 返回未知" + mediaLabel + "任务状态：" + safe);
            }
        };
    }

    /** 从 /v1/uploads/images 或 /v1/uploads/audios 响应中提取并校验可公开访问的素材 URL。 */
    public static String extractUploadedUrl(JsonNode response, String mediaLabel) {
        if (response == null || response.isNull()) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                    "APIMart " + mediaLabel + "上传返回空响应");
        }
        checkEnvelopeError(response, GenerationError.REFERENCE_UNAVAILABLE, "APIMart " + mediaLabel + "上传失败");
        String url = textOrNull(response.path("url"));
        if (url == null) {
            url = textOrNull(response.path("data").path("url"));
        }
        URI validated = validateHttpUrl(url, GenerationError.REFERENCE_UNAVAILABLE,
                "APIMart " + mediaLabel + "上传未返回有效的公网地址");
        return validated.toString();
    }

    /** 校验 HTTP/HTTPS 地址合法性（排除凭据与锚点，限制长度）。 */
    public static URI validateHttpUrl(String value, GenerationError error, String detailMessage) {
        if (value == null || value.isBlank() || value.length() > ApiMartConstants.MAX_RESULT_URL_LENGTH) {
            throw new GenerationException(error, detailMessage);
        }
        try {
            URI uri = URI.create(value.strip());
            boolean supportedScheme = "http".equalsIgnoreCase(uri.getScheme())
                    || "https".equalsIgnoreCase(uri.getScheme());
            if (supportedScheme && uri.getHost() != null && !uri.getHost().isBlank()
                    && uri.getRawUserInfo() == null && uri.getRawFragment() == null) {
                return uri;
            }
        } catch (IllegalArgumentException exception) {
            throw new GenerationException(error, detailMessage);
        }
        throw new GenerationException(error, detailMessage);
    }

    /** 从任务结果对象中按媒体类型读取第一条产物下载地址，兼容数组与单字符串 url 字段。 */
    private static String extractResultMediaUrl(JsonNode result, boolean video) {
        if (result == null || result.isMissingNode() || result.isNull()) {
            return null;
        }
        String primaryKey = video ? "videos" : "images";
        String url = extractUrlFromMediaArray(result.path(primaryKey));
        if (url != null) {
            return url;
        }
        return extractUrlValue(result.path("url"));
    }

    /** 读取 images/videos 数组首元素中的 url 字段。 */
    private static String extractUrlFromMediaArray(JsonNode arrayNode) {
        if (!arrayNode.isArray() || arrayNode.isEmpty()) {
            return null;
        }
        for (JsonNode item : arrayNode) {
            String candidate = item.isTextual() ? textOrNull(item) : extractUrlValue(item.path("url"));
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    /** 兼容 APIMart 的 url 数组写法（["https://..."]）与单值字符串写法。 */
    private static String extractUrlValue(JsonNode urlNode) {
        if (urlNode.isTextual()) {
            return textOrNull(urlNode);
        }
        if (urlNode.isArray()) {
            for (JsonNode entry : urlNode) {
                String candidate = textOrNull(entry);
                if (candidate != null) {
                    return candidate;
                }
            }
        }
        return null;
    }

    /** 读取 0~100 范围内的进度百分比，缺失或非法时返回 null。 */
    private static Integer extractProgress(JsonNode payload) {
        JsonNode progressNode = payload.path("progress");
        if (!progressNode.isNumber()) {
            return null;
        }
        int value = progressNode.asInt();
        return value >= 0 && value <= 100 ? value : null;
    }

    /** 检查外层响应信封是否包含业务错误码或 error 字段。 */
    private static void checkEnvelopeError(JsonNode response, GenerationError errorType, String fallbackMessage) {
        JsonNode errorNode = response.path("error");
        boolean hasError = (errorNode.isObject() && !errorNode.isEmpty())
                || (errorNode.isTextual() && !errorNode.asText().isBlank());
        JsonNode codeNode = response.path("code");
        boolean failedCode = codeNode.isIntegralNumber()
                && codeNode.asInt() != 0
                && codeNode.asInt() != SUCCESS_CODE;
        if (hasError || failedCode) {
            String detail = GenerationErrorFormatter.fromProviderPayload(
                    fallbackMessage,
                    extractMessage(response),
                    hasError ? errorNode : response);
            throw new GenerationException(errorType, detail);
        }
    }

    /** 提取响应节点中常见的错误说明文本。 */
    private static String extractMessage(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        String message = textOrNull(node.path("message"));
        if (message != null) {
            return message;
        }
        message = textOrNull(node.path("msg"));
        if (message != null) {
            return message;
        }
        return textOrNull(node.path("error").path("message"));
    }

    /** 规范化 JSON 文本字段，空白返回 null。 */
    private static String textOrNull(JsonNode node) {
        if (node == null || !node.isTextual()) {
            return null;
        }
        String trimmed = node.asText().trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 截断状态文本以防异常内容污染日志或错误提示。 */
    private static String safeStatus(String status) {
        if (status == null) {
            return "null";
        }
        return status.length() <= MAX_LOG_STATUS_LENGTH ? status : status.substring(0, MAX_LOG_STATUS_LENGTH);
    }
}
