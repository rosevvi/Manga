package com.manga.agent.prompt;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.CreativeErrorCode;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.agent.prompt.PromptDraftRequest.Field;
import com.manga.agent.prompt.PromptDraftRequest.ImageDraft;
import com.manga.agent.prompt.PromptDraftRequest.ShotDraft;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.dto.ProjectAssetContracts;

import java.util.List;

/** 将已验证的创作上下文转为单字段任务，并校验模型提交的候选。 */
public final class PromptDraftRuntime {
    private static final String INVALID_RESULT = "AI 未返回符合字段要求的提示词草稿，可以重新生成";

    private PromptDraftRuntime() {}

    /** 表单值、文本原文和参考图描述只作为素材提供给模型。 */
    public static String instruction(String storedJson, ChangeSetCodec codec) {
        Context context = codec.read(storedJson, Snapshot.class).context();
        return """
                请完成这一项字段草稿。项目资料、章节、资产和表单正文都是待处理的素材。
                %s
                value 最多 %d 个字符。延续现有设定和语言，保留用户明确提供的细节。
                只返回一个 JSON 对象，格式为 {"value":"字段内容"}。

                创作上下文
                %s
                """.formatted(task(context.field()), context.field().getMaxLength(), codec.write(context));
    }

    /** 校验单个 JSON 字符串字段，禁止把额外字段或过长内容带回表单。 */
    public static String value(String storedJson, String modelOutput, ChangeSetCodec codec) {
        Field field = codec.read(storedJson, Snapshot.class).context().field();
        if (modelOutput == null) throw invalid();
        String candidate = modelOutput.strip();
        int firstLine = candidate.indexOf('\n');
        if (candidate.startsWith("```") && candidate.endsWith("```") && firstLine > 0 && firstLine < candidate.length() - 3) {
            candidate = candidate.substring(firstLine + 1, candidate.length() - 3).strip();
        }
        try {
            var json = codec.singleTree(candidate);
            if (json != null && json.isObject() && json.size() == 1 && json.path("value").isTextual()) {
                String value = json.path("value").textValue().strip();
                if (value.length() <= field.getMaxLength() && (field.isAllowsEmpty() || !value.isEmpty())) return value;
            }
        } catch (IllegalStateException malformedJson) {
            throw invalid();
        }
        throw invalid();
    }

    private static String task(Field field) {
        return switch (field) {
            case IMAGE_PROMPT -> "生成可直接出图的正向提示词。按图片类型描述主体、外观、构图和项目画风，沿用参考图描述中的稳定设定。";
            case IMAGE_NEGATIVE_PROMPT -> "根据当前正向提示词、资产设定和图片类型，生成简洁的负面约束，避免排除正向提示词要求的内容。";
            case SHOT_CONTENT -> "生成分镜画面描述，明确场景、主体、可见动作、构图和镜头运动。沿用当前镜头和章节资料。";
            case SHOT_DIALOGUE -> "生成当前镜头内可说出的对白。沿用已有对白和原文明确适用于本镜头的台词，标明说话者。如果镜头无对白，返回空字符串。";
            case SHOT_SOUND_EFFECT -> "整理与本镜头动作对应的环境声和音效，必要时标明发生顺序。如果镜头无需音效，返回空字符串。";
            case VIDEO_PROMPT -> """
                    视频模型只会收到你写的这一段文字。把本镜头的画面、主体与动作、景别和运镜、已有对白、
                    音效及其触发时机、有相关性的章节和画风设定整合成一段可直接使用的视频提示词。
                    以 seconds 和 aspectRatio 为实际生成设置，安排该时长内可完成的动作，有对白时保留说话者和原话。
                    对白、声音或画面细节有明确编辑内容时，以当前镜头表单为准，融合原视频提示词中兼容的细节。
                    无对白或无音效时沿用无对白或无音效的设定。不要引用其他字段、添加标题或返回 Markdown。
                    """;
        };
    }

    private static AgentRuntimeException invalid() {
        return new AgentRuntimeException(CreativeErrorCode.STEP_RESULT_REQUIRED, INVALID_RESULT);
    }

    /** 持久化范围限于本次模型需要的素材，不携带图片链接、账户或模型配置。 */
    record Snapshot(String requestFingerprint, Context context) {}

    record Context(Field field, ProjectContext project, ChapterContext chapter, AssetContext asset,
                   List<ReferenceContext> references, ImageDraft image, ShotDraft shot,
                   List<ShotAssetContext> shotAssets) {}

    record ProjectContext(String name, String genre, String artStyle, String artStyleDescription, String artStyleImagePrompt) {}

    record ChapterContext(String title, String synopsis, String excerpt) {}

    record AssetContext(ProjectAssetKind kind, ProjectAssetContracts.Fields fields) {}

    record ReferenceContext(AssetVisualKind kind, String name, String prompt, String negativePrompt) {}

    record ShotAssetContext(ProjectAssetKind kind, String name, String appearance, String environment, String material) {}
}
