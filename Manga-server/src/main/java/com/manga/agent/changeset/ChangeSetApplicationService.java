package com.manga.agent.changeset;

import com.manga.agent.application.DirectorProjectTask;
import com.manga.agent.application.DirectorProjectTaskService;
import com.manga.common.exception.BusinessException;
import com.manga.entity.CreativeChangeSet;
import com.manga.agent.generation.GenerationJobService;
import com.manga.service.ProjectRevisionService;
import com.manga.service.ProjectScriptService;
import com.manga.service.StoryboardShotService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 用户审批事务内唯一的业务应用入口；所有内容变更经领域 Service。 */
@Service
@RequiredArgsConstructor
public class ChangeSetApplicationService {
    private final ProjectRevisionService revisions;
    private final ProjectScriptService scripts;
    private final StoryboardShotService storyboards;
    private final ChangeSetCodec codec;
    private final GenerationJobService generationJobs;
    private final DirectorProjectTaskService tasks;
    private final AssetEditApprovalService assetEdits;
    private final ProjectEditorApplication projectEdits;

    /** 先比较并锁住基础版本；冲突返回结构化结果，成功写入与审批一起提交或回滚。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public ApprovalResult apply(CreativeChangeSet proposal, long userId, String actor, String comment) {
        if (proposal.getSchemaVersion() != ChangeSetConstants.SCHEMA_VERSION || proposal.getStatus() != ChangeSetStatus.PENDING) {
            throw new BusinessException(ChangeSetResponseCode.STATE_CONFLICT);
        }
        ProjectEdit edit = proposal.getKind() == ChangeSetKind.PROJECT_EDIT
                ? codec.read(proposal.getPayloadJson(), ProjectEdit.class) : null;
        if (edit != null) {
            projectEdits.lockApprovalTarget(edit, proposal.getProjectId(), userId);
        }
        if (!revisions.matches(proposal.getProjectId(), userId, proposal.getBaseProjectRevision(),
                proposal.getChapterId(), proposal.getBaseChapterRevision())) {
            return new ApprovalResult(proposal.getChangeSetId(), ApprovalStatus.CONFLICTED, comment, List.of());
        }
        return switch (proposal.getKind()) {
            case SCRIPT -> new ApprovalResult(proposal.getChangeSetId(), ApprovalStatus.APPROVED, comment,
                    List.of(scripts.applyApproved(proposal.getProjectId(), userId, actor, codec.read(proposal.getPayloadJson(), ScriptChangeSet.class))));
            case STORYBOARD -> new ApprovalResult(proposal.getChangeSetId(), ApprovalStatus.APPROVED, comment,
                    storyboards.applyApproved(proposal.getProjectId(), userId, actor, codec.read(proposal.getPayloadJson(), StoryboardChangeSet.class)));
            case IMAGE_GENERATION, VIDEO_GENERATION -> new ApprovalResult(proposal.getChangeSetId(), generationJobs.enqueue(proposal, userId, actor)
                    ? ApprovalStatus.APPROVED : ApprovalStatus.CONFLICTED, comment, List.of());
            case PROJECT_TASK -> new ApprovalResult(proposal.getChangeSetId(), ApprovalStatus.APPROVED, comment, List.of(),
                    tasks.startApproved(userId, proposal.getProjectId(), proposal.getChangeSetId(),
                            codec.read(proposal.getPayloadJson(), DirectorProjectTask.class)).runId());
            case ASSET_EDIT -> assetEdits.apply(proposal, userId, comment);
            case PROJECT_EDIT -> new ApprovalResult(proposal.getChangeSetId(), ApprovalStatus.APPROVED, comment,
                    projectEdits.apply(proposal.getProjectId(), userId, actor, proposal.getBaseProjectRevision(), edit));
        };
    }
}
