package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import org.springframework.stereotype.Component;

import java.util.List;

/** 图片提案只声明镜头和输入，由平台审批并提交生成。 */
@Component
public class ProposeImageGenerationCapability extends AbstractChangeSetCapability {
    private static final long MINIMAX_VERSION = 3;
    private static final long EXTENDED_PROMPT_VERSION = 2;
    private static final int LEGACY_PROMPT_MAX_LENGTH = 4000;
    private static final String PROMPT_FIELD = "prompt";
    /** 供已冻结的图片提案 Blueprint 恢复。 */
    private final List<MangaAgentCapability> legacyVersions;

    /** 注册由平台审批策略处理的图片生成提案工具。 */
    public ProposeImageGenerationCapability(ChangeSetProposalService service, ObjectMapper mapper) {
        super(service, mapper, ChangeSetKind.IMAGE_GENERATION, CapabilityName.PROPOSE_IMAGE_GENERATION,
                "为当前项目镜头提出单张图片生成提案。OpenAI、Agnes 和 MiniMax 必须使用用户选择的 configId、model 和尺寸，不得猜测配置 ID。FAKE 仅用于流程验证。提案提交后，由平台按本轮审批方式处理生成。",
                MINIMAX_VERSION);
        legacyVersions = List.of(initialVersion(input -> {
            if (input != null) {
                requireLegacyLength(input.path(PROMPT_FIELD), PROMPT_FIELD, LEGACY_PROMPT_MAX_LENGTH);
            }
        }), legacyVersion(EXTENDED_PROMPT_VERSION, input -> { }));
    }

    /** 恢复首版时沿用原提示词长度上限。 */
    @Override
    public List<MangaAgentCapability> legacyVersions() {
        return legacyVersions;
    }
}
