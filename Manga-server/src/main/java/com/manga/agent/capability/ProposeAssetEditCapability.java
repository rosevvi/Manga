package com.manga.agent.capability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/** 提交当前项目的资产写入提案，沿用原有审批和领域写入。 */
@Component
public class ProposeAssetEditCapability extends AbstractChangeSetCapability {
    private static final long BILINGUAL_VERSION = 2;
    private static final long EXTENDED_PROMPT_VERSION = 3;
    private static final long MINIMAX_VERSION = 4;
    private static final long UNIFIED_LIMIT_VERSION = 5;
    private static final int LEGACY_PROMPT_MAX_LENGTH = 500;
    private static final int BILINGUAL_PROMPT_MAX_LENGTH = 4000;
    private static final int EXTENDED_PROMPT_MAX_LENGTH = 6000;
    private static final int LEGACY_NEGATIVE_PROMPT_MAX_LENGTH = 300;
    private static final String VISUAL_FIELD = "visual";
    private static final String PROMPT_FIELD = "prompt";
    private static final String NEGATIVE_PROMPT_FIELD = "negativePrompt";
    private static final String PROMPT_ZH_FIELD = "promptZh";
    private static final String NEGATIVE_PROMPT_ZH_FIELD = "negativePromptZh";
    private static final String PROVIDER_FIELD = "provider";
    private static final Set<String> PRE_MINIMAX_PROVIDERS = Set.of("FAKE", "OPENAI", "AGNES");
    private static final Set<String> V4_PROVIDERS = Set.of("FAKE", "OPENAI", "AGNES", "MINIMAX");
    private static final String DESCRIPTION = """
            对当前项目提交一项资产变更提案，平台审批后执行。先从项目目录读取真实资源标识。
            CREATE_ASSET 传 assetKind、fields（含 displayName）和可选 chapterId。UPDATE_ASSET 传 assetId 和需要修改的 fields；未给出的字段保留。
            ATTACH_ASSET / DETACH_ASSET 传 assetId、chapterId，解除关联会保留项目资产。
            SAVE_VISUAL 传 assetId、完整 visual 设置；已有图片项还须传 visualId 且保留需要沿用的旧设置。
            SET_PRIMARY_VISUAL 传 assetId、visualId，图片项须已有生成产物。
            ADOPT_SHOT_IMAGE 传 shotId、visualId、当前 artifactId，将章节关联资产的图片采用为镜头参考图。
            """;

    /** 可供旧 Blueprint 恢复的历史契约。 */
    private final List<MangaAgentCapability> legacyVersions;

    /** 注册当前资产编辑工具（v5：同步 12000 字图片提示词上限与 APIMart）及可恢复的历史版本。 */
    public ProposeAssetEditCapability(ChangeSetProposalService service, ObjectMapper mapper) {
        super(service, mapper, ChangeSetKind.ASSET_EDIT, CapabilityName.PROPOSE_ASSET_EDIT, DESCRIPTION, UNIFIED_LIMIT_VERSION);
        legacyVersions = List.of(
                initialVersion(ProposeAssetEditCapability::validateInitialInput),
                legacyVersion(BILINGUAL_VERSION, ProposeAssetEditCapability::validateBilingualInput),
                legacyVersion(EXTENDED_PROMPT_VERSION,
                        input -> validateExtendedInput(input, PRE_MINIMAX_PROVIDERS)),
                legacyVersion(MINIMAX_VERSION,
                        input -> validateExtendedInput(input, V4_PROVIDERS)));
    }

    /** 恢复历史资产提案时沿用原工具参数。 */
    @Override
    public List<MangaAgentCapability> legacyVersions() {
        return legacyVersions;
    }

    /** 恢复时保留首版字段范围和提示词上限。 */
    private static void validateInitialInput(JsonNode input) {
        if (input == null) {
            return;
        }
        JsonNode visual = input.path(VISUAL_FIELD);
        for (String field : List.of(PROMPT_ZH_FIELD, NEGATIVE_PROMPT_ZH_FIELD)) {
            if (visual.has(field)) {
                throw unsupportedLegacyField(VISUAL_FIELD + "." + field);
            }
        }
        requireLegacyLength(visual.path(PROMPT_FIELD), VISUAL_FIELD + "." + PROMPT_FIELD, LEGACY_PROMPT_MAX_LENGTH);
        requireLegacyLength(visual.path(NEGATIVE_PROMPT_FIELD), VISUAL_FIELD + "." + NEGATIVE_PROMPT_FIELD,
                LEGACY_NEGATIVE_PROMPT_MAX_LENGTH);
        requireLegacyProvider(visual, PRE_MINIMAX_PROVIDERS);
    }

    /** 保留原双语资产工具的正向提示词长度约束。 */
    private static void validateBilingualInput(JsonNode input) {
        if (input == null) {
            return;
        }
        JsonNode visual = input.path(VISUAL_FIELD);
        requireLegacyLength(visual.path(PROMPT_FIELD), VISUAL_FIELD + "." + PROMPT_FIELD, BILINGUAL_PROMPT_MAX_LENGTH);
        requireLegacyLength(visual.path(PROMPT_ZH_FIELD), VISUAL_FIELD + "." + PROMPT_ZH_FIELD, BILINGUAL_PROMPT_MAX_LENGTH);
        requireLegacyProvider(visual, PRE_MINIMAX_PROVIDERS);
    }

    /** 保留 v3 / v4 历史资产工具的 6000 字提示词上限及对应服务商枚举范围。 */
    private static void validateExtendedInput(JsonNode input, Set<String> allowedProviders) {
        if (input == null) {
            return;
        }
        JsonNode visual = input.path(VISUAL_FIELD);
        requireLegacyLength(visual.path(PROMPT_FIELD), VISUAL_FIELD + "." + PROMPT_FIELD, EXTENDED_PROMPT_MAX_LENGTH);
        requireLegacyLength(visual.path(PROMPT_ZH_FIELD), VISUAL_FIELD + "." + PROMPT_ZH_FIELD, EXTENDED_PROMPT_MAX_LENGTH);
        requireLegacyProvider(visual, allowedProviders);
    }

    /** 校验历史版本资产图片项允许使用的生图服务商。 */
    private static void requireLegacyProvider(JsonNode visual, Set<String> allowedProviders) {
        JsonNode providerNode = visual.path(PROVIDER_FIELD);
        if (providerNode.isTextual() && !allowedProviders.contains(providerNode.textValue())) {
            throw unsupportedLegacyField(VISUAL_FIELD + "." + PROVIDER_FIELD);
        }
    }
}
