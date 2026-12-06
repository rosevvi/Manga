package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import org.springframework.stereotype.Component;

import java.util.List;

/** 为当前项目镜头创建视频提案，交由现有审批和生成流程执行。 */
@Component
public class ProposeVideoGenerationCapability extends AbstractChangeSetCapability {
    private static final long EXTENDED_PROMPT_VERSION = 2;
    private static final int LEGACY_PROMPT_MAX_LENGTH = 4000;
    private static final String PROMPT_FIELD = "prompt";
    /** 供已冻结的视频提案 Blueprint 恢复。 */
    private final List<MangaAgentCapability> legacyVersions;

    /** 视频提案沿用项目归属、镜头校验和审批策略。 */
    public ProposeVideoGenerationCapability(ChangeSetProposalService service, ObjectMapper mapper) {
        super(service, mapper, ChangeSetKind.VIDEO_GENERATION, CapabilityName.PROPOSE_VIDEO_GENERATION,
                "为当前项目的一个分镜镜头提交视频生成提案。指定配置时须使用当前用户实际拥有的视频配置 ID；省略时使用用户默认视频配置。审批通过后由平台发起生成作业。",
                EXTENDED_PROMPT_VERSION);
        legacyVersions = List.of(initialVersion(input -> {
            if (input != null) {
                requireLegacyLength(input.path(PROMPT_FIELD), PROMPT_FIELD, LEGACY_PROMPT_MAX_LENGTH);
            }
        }));
    }

    /** 恢复首版时沿用原提示词长度上限。 */
    @Override
    public List<MangaAgentCapability> legacyVersions() {
        return legacyVersions;
    }
}
