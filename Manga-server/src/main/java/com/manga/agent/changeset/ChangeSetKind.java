package com.manga.agent.changeset;

/** 可审批的业务变更类型；分镜提案只追加草稿，不删除已有镜头。 */
public enum ChangeSetKind {
    /** 新建或完整替换一个章节。 */
    SCRIPT,
    /** 在一个章节下批量追加分镜草稿。 */
    STORYBOARD,
    /** 批准后提交单张镜头图片作业，不在审批事务调用供应商。 */
    IMAGE_GENERATION,
    /** 批准后提交单个镜头视频作业。 */
    VIDEO_GENERATION,
    /** 确认后启动会直接登记结果的项目任务。 */
    PROJECT_TASK,
    /** 手动资产资料、图片设置和章节引用的审批编辑。 */
    ASSET_EDIT,
    /** 项目资料与既有章节、分镜、产物的审批编辑。 */
    PROJECT_EDIT;

    /** 这类提案批准后应等待外部作业。 */
    public boolean waitsForJob() { return this == IMAGE_GENERATION || this == VIDEO_GENERATION; }

    /** 章节和分镜创作提案需要绑定上游评审通过的候选。 */
    public boolean usesReviewedCandidate() {
        return this == SCRIPT || this == STORYBOARD;
    }
}
