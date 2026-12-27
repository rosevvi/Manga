package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import org.springframework.stereotype.Component;

/** 让助手对项目资料、章节提交可审批的编辑。 */
@Component
public class ProposeProjectEditCapability extends AbstractChangeSetCapability {
    /** 绑定现有审批平面，模型不能直接写入业务表。 */
    public ProposeProjectEditCapability(ChangeSetProposalService service, ObjectMapper mapper) {
        super(service, mapper, ChangeSetKind.PROJECT_EDIT, CapabilityName.PROPOSE_PROJECT_EDIT, """
                为当前项目提交一项编辑提案。UPDATE_PROJECT_METADATA 传 metadata，SET_WORKFLOW_STAGE 传 workflowStage。
                DELETE_SCRIPT_CHAPTER 传 chapterId。修改资料仅提供实际变化的字段。
                所有目标使用从当前项目工具读取的标识。等待审批结果后才能报告写入。
                """, 3L);
    }
}
