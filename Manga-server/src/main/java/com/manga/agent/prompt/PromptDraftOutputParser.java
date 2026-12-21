package com.manga.agent.prompt;

import com.fasterxml.jackson.core.io.JsonEOFException;
import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.CreativeErrorCode;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.agent.prompt.PromptDraftRequest.Field;
import com.manga.common.constant.WorldVisualBibleConstants;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.dto.ProjectAssetContracts;
import com.manga.dto.WorldBibleDraftPayload;
import com.manga.dto.WorldBibleSceneTopologyPatch;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 负责解析并校验提示词设计师、美术概念设计师与视觉演出导演返回的结构化 JSON 结果：
 * 统一处理双语文本、资产档案、世界美术圣经与场景拓扑输出校验、安全容错修复及平滑句界裁剪。
 */
@Slf4j
public final class PromptDraftOutputParser {

    /** 资产档案字段平滑句界截断的最小保留比例阈值。 */
    private static final double SENTENCE_BOUNDARY_MIN_RATIO = 0.7;
    /** 资产档案各字段对应的数据库字符上限常量。 */
    private static final int ASSET_OVERVIEW_MAX_CHARS = 2000;
    private static final int ASSET_ROLE_LABEL_MAX_CHARS = 40;
    private static final int ASSET_AGE_GROUP_MAX_CHARS = 40;
    private static final int ASSET_SHORT_DESC_MAX_CHARS = 300;
    private static final int ASSET_LONG_DESC_MAX_CHARS = 800;

    /** 禁止实例化工具类。 */
    private PromptDraftOutputParser() {
    }

    /**
     * 解析并校验模型针对持久化草稿快照返回的结构化结果。
     *
     * @param storedJson 存储在 CreativeStep 中的快照 JSON
     * @param modelOutput 模型原始输出文本
     * @param codec 规范化 JSON 编解码器
     * @param stepId 创作步骤标识
     * @return 清洗并校验通过后的输出结果
     */
    public static PromptDraftOutput parse(
            String storedJson,
            String modelOutput,
            ChangeSetCodec codec,
            String stepId) {
        PromptDraftSnapshot snapshot = codec.read(storedJson, PromptDraftSnapshot.class);
        Field field = resolveField(snapshot);
        PromptDraftMode mode = PromptDraftMode.resolve(snapshot.mode());
        int responseChars = modelOutput == null ? 0 : modelOutput.length();
        if (!StringUtils.hasText(modelOutput)) {
            throw invalidOutput(stepId, field, mode, "EMPTY_RESPONSE", responseChars, null, null);
        }
        String candidate = PromptDraftJsonExtractor.stripCodeFence(modelOutput.strip());
        JsonNode json = parseStructuredJsonObject(candidate, codec, stepId, field, mode, responseChars);
        if (json == null || !json.isObject()) {
            throw invalidOutput(stepId, field, mode, "EXPECTED_JSON_OBJECT", responseChars, null, null);
        }
        if (mode == PromptDraftMode.GENERATE && field == Field.ASSET_PROFILE) {
            return parseAssetProfileOutput(Objects.requireNonNull(snapshot.context()), json, codec, stepId, responseChars);
        }
        if (mode == PromptDraftMode.GENERATE && field == Field.WORLD_VISUAL_BIBLE) {
            return parseWorldVisualBibleOutput(json, codec, stepId, responseChars);
        }
        return parseTextFieldOutput(json, field, mode, stepId, responseChars);
    }

    /**
     * 将轻微超长的字段按最近的句末标点平滑截断至列上限，避免因超出少量字符丢弃整份概念设计。
     *
     * @param raw 原始文本
     * @param maxChars 允许的最大字符数
     * @return 规范化且不超过上限的文本
     */
    public static String clampToSentenceBoundary(String raw, int maxChars) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        String trimmed = raw.strip();
        if (trimmed.length() <= maxChars) {
            return trimmed;
        }
        String cut = trimmed.substring(0, maxChars);
        int minBoundary = (int) (maxChars * SENTENCE_BOUNDARY_MIN_RATIO);
        int lastSentence = -1;
        for (int i = cut.length() - 1; i >= minBoundary; i--) {
            char ch = cut.charAt(i);
            if (ch == '。' || ch == '！' || ch == '？' || ch == '；' || ch == '.' || ch == '!' || ch == '?' || ch == ';') {
                lastSentence = i;
                break;
            }
        }
        return lastSentence >= minBoundary ? cut.substring(0, lastSentence + 1).strip() : cut.strip();
    }

    /** 校验标准单语或双语文本字段（{"value":"..."} / {"value":"...","zh":"..."}）输出。 */
    private static PromptDraftOutput parseTextFieldOutput(
            JsonNode json,
            Field field,
            PromptDraftMode mode,
            String stepId,
            int responseChars) {
        boolean allowsEmpty = mode == PromptDraftMode.GENERATE && field.isAllowsEmpty();
        boolean expectsBilingual = mode == PromptDraftMode.GENERATE && field.getDefaultLanguage().isEnglish();
        JsonNode valueNode = json.path(PromptDraftConstants.JSON_VALUE_FIELD);
        if (!valueNode.isTextual()) {
            throw invalidOutput(stepId, field, mode, "INVALID_VALUE_FIELD", responseChars, null, null);
        }
        String primary = valueNode.textValue().strip();
        int valueChars = primary.length();
        if (valueChars > field.getMaxLength()) {
            throw invalidLength(stepId, field, mode, "INVALID_VALUE_LENGTH", responseChars, valueChars, null, valueChars);
        }
        if (!allowsEmpty && primary.isEmpty()) {
            throw invalidOutput(stepId, field, mode, "INVALID_VALUE_LENGTH", responseChars, valueChars, null);
        }
        if (json.size() == 1) {
            return new PromptDraftOutput(primary, null);
        }
        JsonNode zhNode = json.path(PromptDraftConstants.JSON_ZH_FIELD);
        if (!expectsBilingual || json.size() != 2 || zhNode.isMissingNode()) {
            throw invalidOutput(stepId, field, mode, "UNEXPECTED_JSON_FIELDS", responseChars, valueChars, null);
        }
        if (!zhNode.isTextual()) {
            throw invalidOutput(stepId, field, mode, "INVALID_ZH_FIELD", responseChars, valueChars, null);
        }
        String zh = zhNode.textValue().strip();
        if (zh.length() > field.getMaxLength()) {
            throw invalidLength(stepId, field, mode, "INVALID_ZH_LENGTH", responseChars, valueChars, zh.length(), zh.length());
        }
        return new PromptDraftOutput(primary, zh.isEmpty() ? null : zh);
    }

    /** 校验并规范化《世界美术圣经》及场景空间拓扑结构化 JSON，平滑裁剪轻微超长段落并过滤非法拓扑条目。 */
    private static PromptDraftOutput parseWorldVisualBibleOutput(
            JsonNode json,
            ChangeSetCodec codec,
            String stepId,
            int responseChars) {
        JsonNode root = unwrapStructuredNode(json, codec);
        String renderingMedium = readWorldBibleSection(root, WorldVisualBibleConstants.KEY_RENDERING_MEDIUM, stepId, responseChars);
        String colorScript = readWorldBibleSection(root, WorldVisualBibleConstants.KEY_COLOR_SCRIPT, stepId, responseChars);
        String architectureMaterials = readWorldBibleSection(root, WorldVisualBibleConstants.KEY_ARCHITECTURE_MATERIALS, stepId, responseChars);
        String natureLandscape = readWorldBibleSection(root, WorldVisualBibleConstants.KEY_NATURE_LANDSCAPE, stepId, responseChars);
        String avoidRules = readWorldBibleSection(root, WorldVisualBibleConstants.KEY_AVOID_RULES, stepId, responseChars);
        if (!StringUtils.hasText(renderingMedium)
                && !StringUtils.hasText(colorScript)
                && !StringUtils.hasText(architectureMaterials)
                && !StringUtils.hasText(natureLandscape)) {
            throw invalidOutput(stepId, Field.WORLD_VISUAL_BIBLE, PromptDraftMode.GENERATE,
                    "EMPTY_WORLD_VISUAL_BIBLE", responseChars, 0, null);
        }
        List<WorldBibleSceneTopologyPatch> topology = parseSceneTopologyArray(root.get(WorldVisualBibleConstants.KEY_SCENE_TOPOLOGY));
        WorldBibleDraftPayload payload = new WorldBibleDraftPayload(
                renderingMedium,
                colorScript,
                architectureMaterials,
                natureLandscape,
                avoidRules,
                topology);
        String serialized = codec.write(payload);
        if (serialized.length() > Field.WORLD_VISUAL_BIBLE.getMaxLength()) {
            throw invalidLength(stepId, Field.WORLD_VISUAL_BIBLE, PromptDraftMode.GENERATE,
                    "INVALID_VALUE_LENGTH", responseChars, serialized.length(), null, serialized.length());
        }
        return new PromptDraftOutput(serialized, null);
    }

    /** 读取《世界美术圣经》单个文本维度并按安全上限平滑裁剪。 */
    private static String readWorldBibleSection(JsonNode root, String key, String stepId, int responseChars) {
        JsonNode node = root.get(key);
        if (node == null || node.isNull()) {
            return "";
        }
        if (!node.isTextual()) {
            throw invalidOutput(stepId, Field.WORLD_VISUAL_BIBLE, PromptDraftMode.GENERATE,
                    "INVALID_WORLD_BIBLE_FIELD_" + key, responseChars, null, null);
        }
        return clampToSentenceBoundary(node.textValue(), WorldVisualBibleConstants.SECTION_MAX_LENGTH);
    }

    /** 容错解析《世界美术圣经》中的场景空间拓扑数组，忽略空名或结构不合法项。 */
    private static List<WorldBibleSceneTopologyPatch> parseSceneTopologyArray(JsonNode arrayNode) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return List.of();
        }
        List<WorldBibleSceneTopologyPatch> result = new ArrayList<>();
        for (JsonNode item : arrayNode) {
            if (item == null || !item.isObject()) {
                continue;
            }
            String sceneName = textFieldOrEmpty(item, "sceneName");
            if (!StringUtils.hasText(sceneName)) {
                continue;
            }
            String parentSceneName = textFieldOrEmpty(item, "parentSceneName");
            String spatialRelation = clampToSentenceBoundary(
                    textFieldOrEmpty(item, "spatialRelation"),
                    WorldVisualBibleConstants.SPATIAL_RELATION_MAX_LENGTH);
            result.add(new WorldBibleSceneTopologyPatch(
                    sceneName,
                    StringUtils.hasText(parentSceneName) ? parentSceneName : null,
                    StringUtils.hasText(spatialRelation) ? spatialRelation : null));
        }
        return List.copyOf(result);
    }

    /** 校验并规范化美术概念设计师返回的扁平 JSON，保留原资产名、按类别过滤字段并对轻微超长字段做平滑句界截断。 */
    private static PromptDraftOutput parseAssetProfileOutput(
            PromptDraftContext context,
            JsonNode json,
            ChangeSetCodec codec,
            String stepId,
            int responseChars) {
        if (context.asset() == null || context.asset().kind() == null || context.asset().fields() == null) {
            throw invalidOutput(stepId, Field.ASSET_PROFILE, PromptDraftMode.GENERATE, "MISSING_ASSET_CONTEXT", responseChars, null, null);
        }
        JsonNode profileNode = unwrapStructuredNode(json, codec);
        ProjectAssetKind kind = context.asset().kind();
        ProjectAssetContracts.Fields baseline = context.asset().fields();
        if (!hasRecognizedAssetField(profileNode, kind)) {
            throw invalidOutput(stepId, Field.ASSET_PROFILE, PromptDraftMode.GENERATE, "UNEXPECTED_ASSET_PROFILE_FIELDS", responseChars, null, null);
        }
        String displayName = StringUtils.hasText(baseline.displayName()) ? baseline.displayName().strip() : "";
        String overview = readAssetProfileField(profileNode, "overview", baseline.overview(), ASSET_OVERVIEW_MAX_CHARS, stepId, responseChars);
        String roleLabel = kind == ProjectAssetKind.CHARACTER
                ? readAssetProfileField(profileNode, "roleLabel", baseline.roleLabel(), ASSET_ROLE_LABEL_MAX_CHARS, stepId, responseChars) : "";
        String identityDescription = kind == ProjectAssetKind.CHARACTER
                ? readAssetProfileField(profileNode, "identityDescription", baseline.identityDescription(), ASSET_SHORT_DESC_MAX_CHARS, stepId, responseChars) : "";
        String ageGroup = kind == ProjectAssetKind.CHARACTER
                ? readAssetProfileField(profileNode, "ageGroup", baseline.ageGroup(), ASSET_AGE_GROUP_MAX_CHARS, stepId, responseChars) : "";
        String appearanceDescription = kind == ProjectAssetKind.CHARACTER
                ? readAssetProfileField(profileNode, "appearanceDescription", baseline.appearanceDescription(), ASSET_LONG_DESC_MAX_CHARS, stepId, responseChars) : "";
        String costumeDescription = kind == ProjectAssetKind.CHARACTER
                ? readAssetProfileField(profileNode, "costumeDescription", baseline.costumeDescription(), ASSET_LONG_DESC_MAX_CHARS, stepId, responseChars) : "";
        String locationDescription = kind == ProjectAssetKind.SCENE
                ? readAssetProfileField(profileNode, "locationDescription", baseline.locationDescription(), ASSET_SHORT_DESC_MAX_CHARS, stepId, responseChars) : "";
        String environmentDescription = kind == ProjectAssetKind.SCENE
                ? readAssetProfileField(profileNode, "environmentDescription", baseline.environmentDescription(), ASSET_LONG_DESC_MAX_CHARS, stepId, responseChars) : "";
        String lightingDescription = kind == ProjectAssetKind.SCENE
                ? readAssetProfileField(profileNode, "lightingDescription", baseline.lightingDescription(), ASSET_SHORT_DESC_MAX_CHARS, stepId, responseChars) : "";
        String materialDescription = kind == ProjectAssetKind.PROP
                ? readAssetProfileField(profileNode, "materialDescription", baseline.materialDescription(), ASSET_SHORT_DESC_MAX_CHARS, stepId, responseChars) : "";
        boolean hasContent = switch (kind) {
            case CHARACTER -> StringUtils.hasText(overview) || StringUtils.hasText(appearanceDescription) || StringUtils.hasText(costumeDescription);
            case SCENE -> StringUtils.hasText(overview) || StringUtils.hasText(environmentDescription)
                    || StringUtils.hasText(locationDescription) || StringUtils.hasText(lightingDescription);
            case PROP -> StringUtils.hasText(overview) || StringUtils.hasText(materialDescription);
        };
        if (!hasContent) {
            throw invalidOutput(stepId, Field.ASSET_PROFILE, PromptDraftMode.GENERATE, "EMPTY_ASSET_PROFILE", responseChars, 0, null);
        }
        ProjectAssetContracts.Fields enriched = new ProjectAssetContracts.Fields(
                displayName,
                overview,
                roleLabel,
                identityDescription,
                ageGroup,
                appearanceDescription,
                costumeDescription,
                locationDescription,
                environmentDescription,
                lightingDescription,
                materialDescription,
                baseline.parentAssetId(),
                baseline.spatialRelation());
        String serialized = codec.write(enriched);
        if (serialized.length() > Field.ASSET_PROFILE.getMaxLength()) {
            throw invalidLength(stepId, Field.ASSET_PROFILE, PromptDraftMode.GENERATE,
                    "INVALID_VALUE_LENGTH", responseChars, serialized.length(), null, serialized.length());
        }
        return new PromptDraftOutput(serialized, null);
    }

    /** 容错解包模型偶发将结构化 JSON 包裹在 {"value": ...} 中的情况。 */
    private static JsonNode unwrapStructuredNode(JsonNode json, ChangeSetCodec codec) {
        if (json.size() == 1 && json.has(PromptDraftConstants.JSON_VALUE_FIELD)) {
            JsonNode wrapped = json.get(PromptDraftConstants.JSON_VALUE_FIELD);
            if (wrapped.isObject()) {
                return wrapped;
            }
            if (wrapped.isTextual()) {
                String inner = PromptDraftJsonExtractor.stripCodeFence(wrapped.textValue().strip());
                if (inner.startsWith("{")) {
                    try {
                        JsonNode parsed = codec.singleTree(inner);
                        if (parsed != null && parsed.isObject()) {
                            return parsed;
                        }
                    } catch (IllegalStateException ignored) {
                        // 交由后续字段校验统一报错
                    }
                }
            }
        }
        return json;
    }

    /** 确认返回的 JSON 至少包含一个当前资产类别合法的设定键，避免接受完全无关的 JSON 对象。 */
    private static boolean hasRecognizedAssetField(JsonNode node, ProjectAssetKind kind) {
        if (node.has("overview")) {
            return true;
        }
        return switch (kind) {
            case CHARACTER -> node.has("roleLabel") || node.has("identityDescription") || node.has("ageGroup")
                    || node.has("appearanceDescription") || node.has("costumeDescription");
            case SCENE -> node.has("locationDescription") || node.has("environmentDescription") || node.has("lightingDescription");
            case PROP -> node.has("materialDescription");
        };
    }

    /** 读取单个资产设定字段，缺失或留空时回退既有值，超长时按自然句界平滑裁剪至数据库上限。 */
    private static String readAssetProfileField(
            JsonNode node,
            String key,
            String fallback,
            int maxChars,
            String stepId,
            int responseChars) {
        JsonNode valueNode = node.get(key);
        if (valueNode == null || valueNode.isNull()) {
            return clampToSentenceBoundary(fallback, maxChars);
        }
        if (!valueNode.isTextual()) {
            throw invalidOutput(stepId, Field.ASSET_PROFILE, PromptDraftMode.GENERATE,
                    "INVALID_ASSET_FIELD_" + key, responseChars, null, null);
        }
        String text = valueNode.textValue().strip();
        if (text.isEmpty()) {
            return clampToSentenceBoundary(fallback, maxChars);
        }
        return clampToSentenceBoundary(text, maxChars);
    }

    /** 优先严格解析单个 JSON 对象；仅在模型附带前后说明或字符串内含未转义控制符时做安全提取修复，仍拒绝截断与多对象拼贴。 */
    private static JsonNode parseStructuredJsonObject(
            String candidate,
            ChangeSetCodec codec,
            String stepId,
            Field field,
            PromptDraftMode mode,
            int responseChars) {
        IllegalStateException firstFailure;
        try {
            return codec.singleTree(candidate);
        } catch (IllegalStateException failure) {
            firstFailure = failure;
        }
        if (firstFailure.getCause() instanceof JsonEOFException) {
            throw invalidOutput(stepId, field, mode, "INCOMPLETE_JSON", responseChars, null, null);
        }
        String extracted = PromptDraftJsonExtractor.extractEmbeddedJsonObject(candidate);
        if (extracted != null) {
            try {
                return codec.singleTree(extracted);
            } catch (IllegalStateException secondFailure) {
                if (secondFailure.getCause() instanceof JsonEOFException) {
                    throw invalidOutput(stepId, field, mode, "INCOMPLETE_JSON", responseChars, null, null);
                }
                String escaped = PromptDraftJsonExtractor.escapeUnescapedControlCharsInStrings(extracted);
                if (!escaped.equals(extracted)) {
                    try {
                        return codec.singleTree(escaped);
                    } catch (IllegalStateException ignored) {
                        // 交由统一错误路径拒绝
                    }
                }
            }
        }
        String escapedCandidate = PromptDraftJsonExtractor.escapeUnescapedControlCharsInStrings(candidate);
        if (!escapedCandidate.equals(candidate)) {
            try {
                return codec.singleTree(escapedCandidate);
            } catch (IllegalStateException ignored) {
                // 交由统一错误路径拒绝
            }
        }
        throw invalidOutput(stepId, field, mode, "MALFORMED_JSON", responseChars, null, null);
    }

    /** 读取 JSON 对象中的字符串字段并去除首尾空白。 */
    private static String textFieldOrEmpty(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isTextual() ? value.textValue().strip() : "";
    }

    /** 从快照中解析目标字段枚举，同时兼容起草模式与互译模式。 */
    private static Field resolveField(PromptDraftSnapshot snapshot) {
        PromptDraftMode mode = PromptDraftMode.resolve(snapshot.mode());
        if (mode == PromptDraftMode.TRANSLATE && snapshot.translation() != null) {
            return snapshot.translation().field();
        }
        if (snapshot.context() != null) {
            return snapshot.context().field();
        }
        throw invalid();
    }

    /** 只记录校验分支和长度，模型正文与解析异常内容不进入日志。 */
    private static AgentRuntimeException invalidOutput(String stepId, Field field, PromptDraftMode mode,
            String reason, int responseChars, Integer valueChars, Integer zhChars) {
        log.warn("Prompt draft output rejected stepId={} field={} mode={} reason={} responseChars={} "
                        + "valueChars={} zhChars={} maxFieldChars={}",
                stepId, field, mode, reason, responseChars, valueChars, zhChars, field.getMaxLength());
        return invalid();
    }

    /** 记录超长拒绝日志并返回带明确字数信息的友好提示，便于用户重试或精简引导词。 */
    private static AgentRuntimeException invalidLength(String stepId, Field field, PromptDraftMode mode,
            String reason, int responseChars, Integer valueChars, Integer zhChars, int actualChars) {
        log.warn("Prompt draft output rejected stepId={} field={} mode={} reason={} responseChars={} "
                        + "valueChars={} zhChars={} maxFieldChars={}",
                stepId, field, mode, reason, responseChars, valueChars, zhChars, field.getMaxLength());
        return new AgentRuntimeException(
                CreativeErrorCode.STEP_RESULT_REQUIRED,
                "AI 生成的内容超出字段长度上限（当前 %d 字，上限 %d 字），请重新生成或适当精简引导要求"
                        .formatted(actualChars, field.getMaxLength()));
    }

    /** 构造模型结果不符合字段协议时的统一运行时异常。 */
    private static AgentRuntimeException invalid() {
        return new AgentRuntimeException(CreativeErrorCode.STEP_RESULT_REQUIRED, PromptDraftConstants.INVALID_RESULT_MESSAGE);
    }
}
