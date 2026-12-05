package com.manga.agent.capability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import org.springframework.stereotype.Component;

import java.util.List;

/** 让助手对项目资料、章节、镜头及生成图片采用提交可审批的编辑。 */
@Component
public class ProposeProjectEditCapability extends AbstractChangeSetCapability {
    private static final long BILINGUAL_VERSION = 2;
    private static final String SHOT_FIELD = "shot";
    private static final String VIDEO_PROMPT_ZH_FIELD = "videoPromptZh";
    /** 可供旧 Blueprint 恢复的项目编辑工具版本。 */
    private final List<MangaAgentCapability> legacyVersions;

    /** 绑定现有审批平面，模型不能直接写入业务表。 */
    public ProposeProjectEditCapability(ChangeSetProposalService service, ObjectMapper mapper) {
        super(service, mapper, ChangeSetKind.PROJECT_EDIT, CapabilityName.PROPOSE_PROJECT_EDIT, """
                为当前项目提交一项编辑提案。UPDATE_PROJECT_METADATA 传 metadata，SET_WORKFLOW_STAGE 传 workflowStage。
                UPDATE_STORYBOARD_SHOT 传 shotId 和 shot，DELETE_STORYBOARD_SHOT 传 shotId，
                REORDER_STORYBOARD_SHOTS 传覆盖本项目的完整 shotIds，DELETE_SCRIPT_CHAPTER 传 chapterId，
                ADOPT_GENERATED_IMAGE 传已成功镜头图片作业的 jobId。
                修改资料与镜头仅提供实际变化的字段。移动镜头用 shot.chapterId，解除章节归属用 shot.detachChapter=true。
                所有目标使用从当前项目工具读取的标识。等待审批结果后才能报告写入。
                """, BILINGUAL_VERSION);
        legacyVersions = List.of(initialVersion(ProposeProjectEditCapability::validateInitialInput));
    }

    /** 恢复历史项目提案时沿用原工具参数。 */
    @Override
    public List<MangaAgentCapability> legacyVersions() {
        return legacyVersions;
    }

    /** 首版工具调用无法修改后来加入的视频译文字段。 */
    private static void validateInitialInput(JsonNode input) {
        if (input != null && input.path(SHOT_FIELD).has(VIDEO_PROMPT_ZH_FIELD)) {
            throw unsupportedLegacyField(SHOT_FIELD + "." + VIDEO_PROMPT_ZH_FIELD);
        }
    }

}
