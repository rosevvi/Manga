package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import com.manga.agent.changeset.ProjectEdit;
import com.manga.common.enums.ProjectStatus;
import com.manga.common.enums.ProjectVisibilityScope;
import com.manga.common.enums.ProjectWorkflowStage;
import com.manga.common.enums.StoryboardShotStatus;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.stream.Collectors;

import static com.manga.common.constant.ValidationConstants.SHOT_DURATION_MAX_SECONDS;

/** 让助手对项目资料、章节、镜头及生成图片采用提交可审批的编辑。 */
@Component
public class ProposeProjectEditCapability extends AbstractChangeSetCapability {
    private static final String SCHEMA = """
            {"type":"object","additionalProperties":false,"required":["action"],"properties":{
              "action":{"type":"string","enum":%s},
              "metadata":{"type":"object","additionalProperties":false,"minProperties":1,"properties":{
                "name":{"type":"string"},"description":{"type":"string"},"genre":{"type":"string"},
                "aspectRatio":{"type":"string"},"visibilityScope":{"type":"string","enum":%s},
                "status":{"type":"string","enum":%s},"artStyle":{"type":"string"},
                "artStyleDescription":{"type":"string"},"artStyleImagePrompt":{"type":"string"}}},
              "workflowStage":{"type":"string","enum":%s},"chapterId":{"type":"integer","minimum":1},
              "shotId":{"type":"integer","minimum":1},
              "shot":{"type":"object","additionalProperties":false,"minProperties":1,"properties":{
                "chapterId":{"type":"integer","minimum":1},"detachChapter":{"type":"boolean"},
                "title":{"type":"string"},"sceneName":{"type":"string"},"shotType":{"type":"string"},
                "cameraMovement":{"type":"string"},"durationSeconds":{"type":"integer","minimum":0,"maximum":%d},
                "content":{"type":"string"},"dialogue":{"type":"string"},"soundEffect":{"type":"string"},
                "notes":{"type":"string"},"status":{"type":"string","enum":%s},"videoPrompt":{"type":"string"}}},
              "shotIds":{"type":"array","minItems":1,"maxItems":%d,"items":{"type":"integer","minimum":1}},
              "jobId":{"type":"string","minLength":1,"maxLength":36}}}
            """.formatted(enumValues(ProjectEdit.Action.class), enumValues(ProjectVisibilityScope.class),
            enumValues(ProjectStatus.class), enumValues(ProjectWorkflowStage.class), SHOT_DURATION_MAX_SECONDS,
            enumValues(StoryboardShotStatus.class), ProjectEdit.MAX_ORDER_SIZE);

    /** 绑定现有审批平面，模型不能直接写入业务表。 */
    public ProposeProjectEditCapability(ChangeSetProposalService service, ObjectMapper mapper) {
        super(service, mapper, ChangeSetKind.PROJECT_EDIT, CapabilityName.PROPOSE_PROJECT_EDIT, """
                为当前项目提交一项编辑提案。UPDATE_PROJECT_METADATA 传 metadata，SET_WORKFLOW_STAGE 传 workflowStage。
                UPDATE_STORYBOARD_SHOT 传 shotId 和 shot，DELETE_STORYBOARD_SHOT 传 shotId，
                REORDER_STORYBOARD_SHOTS 传覆盖本项目的完整 shotIds，DELETE_SCRIPT_CHAPTER 传 chapterId，
                ADOPT_GENERATED_IMAGE 传已成功镜头图片作业的 jobId。
                修改资料与镜头仅提供实际变化的字段。移动镜头用 shot.chapterId，解除章节归属用 shot.detachChapter=true。
                所有目标使用从当前项目工具读取的标识。等待审批结果后才能报告写入。
                """, SCHEMA);
    }

    private static <E extends Enum<E>> String enumValues(Class<E> type) {
        return Arrays.stream(type.getEnumConstants()).map(value -> "\"" + value.name() + "\"")
                .collect(Collectors.joining(",", "[", "]"));
    }
}
