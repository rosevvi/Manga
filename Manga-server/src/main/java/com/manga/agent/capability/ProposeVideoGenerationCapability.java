package com.manga.agent.capability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import org.springframework.stereotype.Component;

import java.util.List;

/** 为当前项目镜头创建视频提案，交由现有审批和生成流程执行。 */
@Component
public class ProposeVideoGenerationCapability extends AbstractChangeSetCapability {
    private static final long EXTENDED_LIMIT_VERSION = 3;
    private static final long V2_PROMPT_VERSION = 2;
    private static final int V1_PROMPT_MAX_LENGTH = 4000;
    private static final int V2_PROMPT_MAX_LENGTH = 6000;
    private static final int LEGACY_MAX_SECONDS = 12;
    private static final String PROMPT_FIELD = "prompt";
    private static final String SECONDS_FIELD = "seconds";
    /** 供已冻结的历史视频提案 Blueprint 恢复。 */
    private final List<MangaAgentCapability> legacyVersions;

    /** 视频提案沿用项目归属、镜头校验和审批策略，当前协议同步对齐 15000 字提示词与最长 15 秒时长上限。 */
    public ProposeVideoGenerationCapability(ChangeSetProposalService service, ObjectMapper mapper) {
        super(service, mapper, ChangeSetKind.VIDEO_GENERATION, CapabilityName.PROPOSE_VIDEO_GENERATION,
                "为当前项目的一个分镜镜头提交视频生成提案。指定配置时须使用当前用户实际拥有的视频配置 ID；省略时使用用户默认视频配置。审批通过后由平台发起生成作业。",
                EXTENDED_LIMIT_VERSION);
        legacyVersions = List.of(
                initialVersion(input -> validateLegacyInput(input, V1_PROMPT_MAX_LENGTH)),
                legacyVersion(V2_PROMPT_VERSION, input -> validateLegacyInput(input, V2_PROMPT_MAX_LENGTH)));
    }

    /** 恢复历史版本（v1 / v2）时沿用原提示词长度与 12 秒时长上限。 */
    @Override
    public List<MangaAgentCapability> legacyVersions() {
        return legacyVersions;
    }

    /** 对历史冻结协议校验提示词长度和 12 秒上限。 */
    private static void validateLegacyInput(JsonNode input, int maxPromptLength) {
        if (input == null) {
            return;
        }
        requireLegacyLength(input.path(PROMPT_FIELD), PROMPT_FIELD, maxPromptLength);
        requireLegacyMaximum(input.path(SECONDS_FIELD), SECONDS_FIELD, LEGACY_MAX_SECONDS);
    }
}
