package com.manga.agent.changeset;

/** 可审批的业务变更类型。 */
public enum ChangeSetKind {
    /** 新建或完整替换一个章节。 */
    SCRIPT,
    /** 批准后提交单张资产图片作业，不在审批事务调用供应商。 */
    IMAGE_GENERATION,
    /** 确认后启动会直接登记结果的项目任务。 */
    PROJECT_TASK,
    /** 手动资产资料、图片设置和章节引用的审批编辑。 */
    ASSET_EDIT,
    /** 项目资料与既有章节的审批编辑。 */
    PROJECT_EDIT;

    /** 这类提案批准后应等待外部作业。 */
    public boolean waitsForJob() { return this == IMAGE_GENERATION; }
}
