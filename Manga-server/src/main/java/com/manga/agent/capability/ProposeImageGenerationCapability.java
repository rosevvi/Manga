package com.manga.agent.capability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/** 图片提案只声明镜头和输入，由平台审批并提交生成。 */
@Component
public class ProposeImageGenerationCapability extends AbstractChangeSetCapability {
    private static final long UNIFIED_LIMIT_VERSION = 4;
    private static final long MINIMAX_VERSION = 3;
    private static final long EXTENDED_PROMPT_VERSION = 2;
    private static final int V1_PROMPT_MAX_LENGTH = 4000;
    private static final int LEGACY_EXTENDED_PROMPT_MAX_LENGTH = 6000;
    private static final String PROMPT_FIELD = "prompt";
    private static final String PROVIDER_FIELD = "provider";
    private static final Set<String> V2_PROVIDERS = Set.of("FAKE", "OPENAI", "AGNES");
    private static final Set<String> V3_PROVIDERS = Set.of("FAKE", "OPENAI", "AGNES", "MINIMAX");
    /** 供已冻结的历史图片提案 Blueprint 恢复。 */
    private final List<MangaAgentCapability> legacyVersions;

    /** 注册由平台审批策略处理的图片生成提案工具，协议对齐 12000 字提示词上限并支持 APIMart。 */
    public ProposeImageGenerationCapability(ChangeSetProposalService service, ObjectMapper mapper) {
        super(service, mapper, ChangeSetKind.IMAGE_GENERATION, CapabilityName.PROPOSE_IMAGE_GENERATION,
                "为当前项目镜头提出单张图片生成提案。OpenAI、Agnes、MiniMax 和 APIMart 必须使用用户选择的 configId、model 和尺寸，不得猜测配置 ID。FAKE 仅用于流程验证。提案提交后，由平台按本轮审批方式处理生成。",
                UNIFIED_LIMIT_VERSION);
        legacyVersions = List.of(
                initialVersion(input -> validateLegacyInput(input, V1_PROMPT_MAX_LENGTH, V2_PROVIDERS)),
                legacyVersion(EXTENDED_PROMPT_VERSION,
                        input -> validateLegacyInput(input, LEGACY_EXTENDED_PROMPT_MAX_LENGTH, V2_PROVIDERS)),
                legacyVersion(MINIMAX_VERSION,
                        input -> validateLegacyInput(input, LEGACY_EXTENDED_PROMPT_MAX_LENGTH, V3_PROVIDERS)));
    }

    /** 恢复历史版本（v1 / v2 / v3）时沿用原提示词长度与服务商范围约束。 */
    @Override
    public List<MangaAgentCapability> legacyVersions() {
        return legacyVersions;
    }

    /** 校验历史图片提案契约中的提示词长度与服务商白名单。 */
    private static void validateLegacyInput(JsonNode input, int maxPromptLength, Set<String> allowedProviders) {
        if (input == null) {
            return;
        }
        requireLegacyLength(input.path(PROMPT_FIELD), PROMPT_FIELD, maxPromptLength);
        JsonNode providerNode = input.path(PROVIDER_FIELD);
        if (providerNode.isTextual() && !allowedProviders.contains(providerNode.textValue())) {
            throw unsupportedLegacyField(PROVIDER_FIELD);
        }
    }
}
