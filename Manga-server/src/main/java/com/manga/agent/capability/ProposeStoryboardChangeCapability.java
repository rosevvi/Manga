package com.manga.agent.capability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import org.springframework.stereotype.Component;

import java.util.List;

/** 提交单章节批量分镜草稿，仅允许追加。 */
@Component
public class ProposeStoryboardChangeCapability extends AbstractChangeSetCapability {
    private static final long EXTENDED_NOTES_VERSION = 2;
    private static final int LEGACY_NOTES_MAX_LENGTH = 2000;
    private static final String SHOTS_FIELD = "shots";
    private static final String NOTES_FIELD = "notes";
    /** 供已冻结的 v1 分镜草稿 Blueprint 恢复。 */
    private final List<MangaAgentCapability> legacyVersions;

    /** 注册只追加草稿、等待审批的分镜提案能力，当前协议对齐 6000 字导演演出备注上限。 */
    public ProposeStoryboardChangeCapability(ChangeSetProposalService service, ObjectMapper mapper) {
        super(service, mapper, ChangeSetKind.STORYBOARD, CapabilityName.PROPOSE_STORYBOARD_CHANGE,
                "向当前项目的指定章节批量追加分镜草稿提案，不删除已有镜头、不生成媒体；提交后等待用户审批。",
                EXTENDED_NOTES_VERSION);
        legacyVersions = List.of(initialVersion(ProposeStoryboardChangeCapability::validateLegacyInput));
    }

    /** 恢复首版分镜提案工具时沿用原 2000 字备注上限。 */
    @Override
    public List<MangaAgentCapability> legacyVersions() {
        return legacyVersions;
    }

    /** 校验首版契约中每个镜头的备注长度不超过 2000 字符。 */
    private static void validateLegacyInput(JsonNode input) {
        if (input == null) {
            return;
        }
        JsonNode shots = input.path(SHOTS_FIELD);
        if (!shots.isArray()) {
            return;
        }
        for (int index = 0; index < shots.size(); index++) {
            requireLegacyLength(shots.get(index).path(NOTES_FIELD),
                    SHOTS_FIELD + "[" + index + "]." + NOTES_FIELD, LEGACY_NOTES_MAX_LENGTH);
        }
    }
}
