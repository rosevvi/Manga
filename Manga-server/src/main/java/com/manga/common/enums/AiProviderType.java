package com.manga.common.enums;

import java.util.List;

/** 定义当前支持配置的 AI 接入协议与服务商类型。 */
public enum AiProviderType {
    /** OpenAI 官方服务。 */
    OPENAI("OpenAI", "https://api.openai.com", true,
            List.of("TEXT", "IMAGE"), "OpenAI 官方模型和兼容的 Responses / Images 能力"),
    /** OpenAI 兼容协议服务。 */
    OPENAI_COMPATIBLE("OpenAI Compatible", "", true,
            List.of("TEXT", "IMAGE"), "兼容 OpenAI 文本与图片协议的第三方网关"),
    /** Agnes 图片和异步视频模型。 */
    AGNES("Agnes AI", "https://apihub.agnes-ai.com", true,
            List.of("VIDEO", "IMAGE"), "Agnes Image Flash 和 Agnes Video 2.5 系列"),
    /** MiniMax 对话及 H3 媒体服务。 */
    MINIMAX("MiniMax", "https://api.minimax.cn", true,
            List.of("TEXT", "IMAGE", "VIDEO"), "MiniMax 对话、H3-Image 图片与 H3 视频"),
    /** 独立的 Vectron H3 视频网关。 */
    VECTRON_MINIMAX("vectronMiniMax", "https://api.vectron.meta-stone.com/v2", true,
            List.of("VIDEO"), "Vectron H3 文生视频、首尾帧与多模态参考"),
    /** APIMart 聚合网关（文本、异步图片、异步视频与素材上传）。 */
    APIMART("APIMart", "https://api.apimart.ai", true,
            List.of("TEXT", "IMAGE", "VIDEO"), "APIMart 聚合网关，支持对话、异步生图与多模态视频生成"),
    /** Anthropic Claude 服务。 */
    ANTHROPIC("Anthropic", "https://api.anthropic.com", true,
            List.of(), "Claude 系列文本与多模态理解模型"),
    /** Google Gemini 服务。 */
    GEMINI("Gemini", "https://generativelanguage.googleapis.com", true,
            List.of(), "Google AI Studio / Gemini Developer API"),
    /** DeepSeek 官方服务。 */
    DEEPSEEK("DeepSeek", "https://api.deepseek.com", true,
            List.of("TEXT"), "DeepSeek 官方 OpenAI 兼容文本模型"),
    /** 阿里云百炼 DashScope 服务。 */
    DASHSCOPE("DashScope", "https://dashscope.aliyuncs.com", true,
            List.of("TEXT"), "阿里云百炼 / DashScope，通义千问文本模型"),
    /** 本地 Ollama 模型服务。 */
    OLLAMA("Ollama", "http://localhost:11434", false,
            List.of(), "本地部署的开源模型服务"),
    /** 火山引擎方舟服务。 */
    VOLCENGINE("Volcengine", "https://ark.cn-beijing.volces.com", true,
            List.of("TEXT"), "火山引擎方舟大模型服务"),
    /** New API 聚合网关。 */
    NEWAPI("New API", "", true,
            List.of("TEXT", "IMAGE"), "OpenAI 兼容聚合网关，可承接多类生成协议"),
    /** 可灵图片与视频服务。 */
    KLING("Kling", "https://api.klingai.com", true,
            List.of(), "可灵图片与视频生成服务"),
    /** 即梦图片与视频服务。 */
    JIMENG("Jimeng", "", true,
            List.of(), "即梦图片与视频生成服务或兼容网关"),
    /** ComfyUI 工作流服务。 */
    COMFYUI("ComfyUI", "http://localhost:8188", false,
            List.of(), "本地或远程 ComfyUI 工作流服务"),
    /** 用户自定义 AI 服务。 */
    CUSTOM("Custom", "", false,
            List.of("TEXT"), "自定义 AI 服务接入配置");

    /** 前端显示名称。 */
    private final String label;
    /** 服务商默认基础地址。 */
    private final String defaultBaseUrl;
    /** 服务商是否要求 API Key。 */
    private final boolean apiKeyRequired;
    /** 已实现的能力。空列表仅供读取历史配置。 */
    private final List<String> capabilities;
    /** AI 服务商描述。 */
    private final String description;

    /** 初始化枚举项元数据。 */
    AiProviderType(
            String label,
            String defaultBaseUrl,
            boolean apiKeyRequired,
            List<String> capabilities,
            String description) {
        this.label = label;
        this.defaultBaseUrl = defaultBaseUrl;
        this.apiKeyRequired = apiKeyRequired;
        this.capabilities = capabilities;
        this.description = description;
    }

    /** 返回服务商显示名称。 */
    public String label() {
        return label;
    }

    /** 返回服务商默认接口地址。 */
    public String defaultBaseUrl() {
        return defaultBaseUrl;
    }

    /** 返回服务商是否要求 API Key。 */
    public boolean apiKeyRequired() {
        return apiKeyRequired;
    }

    /** 返回服务商支持的能力列表。 */
    public List<String> capabilities() {
        return capabilities;
    }

    /** 返回服务商说明。 */
    public String description() {
        return description;
    }
}
