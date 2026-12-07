package com.manga.agent.generation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.codec.DecodingException;
import org.springframework.core.io.buffer.DataBufferLimitException;

import javax.net.ssl.SSLException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

/** 提取并脱敏供应商 HTTP 错误响应、2xx 失败负载和网络异常，直接面向用户展示可读原因。 */
final class GenerationErrorFormatter {
    /** 兼容 manga_generation_job.error_message VARCHAR(500) 的安全显示上限。 */
    static final int MAX_DISPLAY_CHARS = 400;
    private static final int MAX_RAW_PARSE_CHARS = 4096;
    private static final int MAX_SNIPPET_CHARS = 280;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern BEARER_TOKEN = Pattern.compile("(?i)Bearer\\s+[A-Za-z0-9._~+/=-]+");
    private static final Pattern API_KEY_TOKEN = Pattern.compile("\\bsk-[A-Za-z0-9_-]{8,}");
    private static final Pattern SIGNED_URL_QUERY = Pattern.compile("(https?://[^\\s?\"'<>]+)\\?[^\\s\"'<>]+");
    private static final Pattern SECRET_PAIR = Pattern.compile(
            "(?i)(api[_-]?key|access[_-]?token|token|secret|signature|authorization)\\s*([:=])\\s*[^\\s,;\"'}]+");

    private GenerationErrorFormatter() { }

    /** 从非 2xx HTTP 状态码及有界响应正文提取脱敏错误原因。 */
    static String fromHttpResponse(int status, String rawBody) {
        String snippet = clipRaw(rawBody);
        String code = null;
        String message = null;
        if (!snippet.isEmpty() && !looksLikeHtml(snippet)) {
            JsonNode root = tryParseJson(snippet);
            if (root != null && root.isObject()) {
                JsonNode errorNode = root.path("error");
                if (errorNode.isObject()) {
                    code = firstNonBlank(text(errorNode.path("code")), text(errorNode.path("type")));
                    message = firstNonBlank(text(errorNode.path("message")), text(errorNode.path("detail")));
                } else if (errorNode.isTextual()) {
                    message = text(errorNode);
                }
                code = firstNonBlank(code, text(root.path("code")), text(root.path("error_code")), text(root.path("type")));
                message = firstNonBlank(message, text(root.path("message")), text(root.path("detail")),
                        text(root.path("msg")), text(root.path("error_description")));
                if (code != null && code.equals(String.valueOf(status))) {
                    code = null;
                }
            } else {
                message = snippet;
            }
        }
        String safeCode = sanitize(code, 64);
        String safeMessage = sanitize(message, MAX_SNIPPET_CHARS);
        if (safeCode != null && safeMessage != null) {
            return truncate("供应商返回 HTTP " + status + "（" + safeCode + "）：" + safeMessage);
        }
        if (safeMessage != null) {
            return truncate("供应商返回 HTTP " + status + "：" + safeMessage);
        }
        if (safeCode != null) {
            return truncate("供应商返回 HTTP " + status + "（" + safeCode + "）：" + defaultStatusHint(status));
        }
        return truncate("供应商返回 HTTP " + status + "：" + defaultStatusHint(status));
    }

    /** 从 2xx 业务响应中的可选错误字段提取脱敏失败说明。 */
    static String fromProviderPayload(String fallbackPrefix, String messageField, JsonNode errorNode) {
        String code = null;
        String message = messageField;
        if (errorNode != null && !errorNode.isMissingNode() && !errorNode.isNull()) {
            if (errorNode.isObject()) {
                code = firstNonBlank(text(errorNode.path("code")), text(errorNode.path("type")));
                message = firstNonBlank(text(errorNode.path("message")), text(errorNode.path("detail")), message);
            } else if (errorNode.isTextual()) {
                message = firstNonBlank(text(errorNode), message);
            }
        }
        String safeCode = sanitize(code, 64);
        String safeMessage = sanitize(message, MAX_SNIPPET_CHARS);
        if (safeCode != null && safeMessage != null) {
            return truncate(fallbackPrefix + "（" + safeCode + "）：" + safeMessage);
        }
        if (safeMessage != null) {
            return truncate(fallbackPrefix + "：" + safeMessage);
        }
        if (safeCode != null) {
            return truncate(fallbackPrefix + "（" + safeCode + "）");
        }
        return truncate(fallbackPrefix);
    }

    /** 将网络、超时或解析异常映射为不泄露 URL 和凭据的中文诊断原因。 */
    static String fromThrowable(Throwable failure) {
        if (failure == null) {
            return GenerationError.SUBMISSION_UNKNOWN.message();
        }
        Throwable root = failure;
        boolean timeout = false;
        boolean connectTimeout = false;
        boolean payloadLimit = false;
        boolean decoding = false;
        boolean ssl = false;
        boolean unknownHost = false;
        boolean connectFailed = false;
        for (Throwable current = failure; current != null; current = current.getCause()) {
            root = current;
            String simpleName = current.getClass().getSimpleName();
            if (current instanceof DataBufferLimitException) {
                payloadLimit = true;
            } else if (current instanceof DecodingException || current instanceof JsonProcessingException) {
                decoding = true;
            } else if ("ConnectTimeoutException".equals(simpleName)) {
                connectTimeout = true;
            } else if (current instanceof TimeoutException || current instanceof SocketTimeoutException
                    || "ReadTimeoutException".equals(simpleName)
                    || (current instanceof IllegalStateException && current.getMessage() != null
                    && current.getMessage().startsWith("Timeout on blocking read"))) {
                timeout = true;
            } else if (current instanceof UnknownHostException) {
                unknownHost = true;
            } else if (current instanceof SSLException) {
                ssl = true;
            } else if (current instanceof ConnectException || "PrematureCloseException".equals(simpleName)) {
                connectFailed = true;
            }
            if (current.getCause() == current) {
                break;
            }
        }
        if (payloadLimit) return "供应商返回的数据超过平台大小限制";
        if (decoding) return "供应商返回内容格式异常，无法解析响应";
        if (connectTimeout) return "连接供应商超时，请检查网络或代理配置";
        if (timeout) return "请求供应商超时，未收到响应";
        if (unknownHost) return "无法解析供应商域名，请检查网络或代理配置";
        if (ssl) return "与供应商建立安全连接（TLS）失败，请检查网络或代理配置";
        String causeName = root.getClass().getSimpleName();
        if (connectFailed) return truncate("与供应商的网络连接中断，请检查网络或代理配置（" + causeName + "）");
        return truncate("调用供应商失败（" + causeName + "）");
    }

    /** 截断最终入库错误摘要，确保不超过数据库字段长度上限。 */
    static String truncate(String message) {
        if (message == null) return null;
        String cleaned = message.strip();
        if (cleaned.length() <= MAX_DISPLAY_CHARS) return cleaned;
        return cleaned.substring(0, MAX_DISPLAY_CHARS - 1) + "…";
    }

    private static String defaultStatusHint(int status) {
        return switch (status) {
            case 400, 422 -> "请求参数或提示词被供应商拒绝";
            case 401, 403 -> "认证失败或无访问权限，请检查 API Key";
            case 404 -> "供应商接口地址或模型不存在";
            case 429 -> "请求过于频繁或触发限流，请稍后重试";
            case 500 -> "供应商服务内部错误，请稍后重试";
            case 502, 504 -> "供应商网关异常或超时，请稍后重试";
            case 503 -> "供应商服务暂时不可用或队列已满，请稍后重试";
            default -> "供应商服务异常，请稍后重试";
        };
    }

    private static JsonNode tryParseJson(String text) {
        try {
            return JSON.readTree(text);
        } catch (JsonProcessingException exception) {
            return null;
        }
    }

    private static boolean looksLikeHtml(String text) {
        String lower = text.stripLeading().toLowerCase(Locale.ROOT);
        return lower.startsWith("<!doctype") || lower.startsWith("<html") || lower.startsWith("<head") || lower.startsWith("<body");
    }

    private static String clipRaw(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String stripped = raw.strip();
        return stripped.length() <= MAX_RAW_PARSE_CHARS ? stripped : stripped.substring(0, MAX_RAW_PARSE_CHARS);
    }

    private static String sanitize(String value, int maxChars) {
        if (value == null || value.isBlank()) return null;
        String collapsed = value.replaceAll("[\\r\\n\\t]+", " ").replaceAll("\\s{2,}", " ").strip();
        if (collapsed.isEmpty()) return null;
        String redacted = BEARER_TOKEN.matcher(collapsed).replaceAll("Bearer [REDACTED]");
        redacted = API_KEY_TOKEN.matcher(redacted).replaceAll("[REDACTED]");
        redacted = SIGNED_URL_QUERY.matcher(redacted).replaceAll("$1?[REDACTED]");
        redacted = SECRET_PAIR.matcher(redacted).replaceAll("$1$2[REDACTED]");
        if (redacted.length() <= maxChars) return redacted;
        return redacted.substring(0, maxChars - 1) + "…";
    }

    private static String text(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return null;
        if (node.isTextual()) {
            String value = node.asText();
            return value.isBlank() ? null : value;
        }
        if (node.isNumber() || node.isBoolean()) return node.asText();
        return null;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value;
        }
        return null;
    }
}
