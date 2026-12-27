# 创作提案与审批

助手通过工具提出业务变更，`ChangeSetProposalService` 保存提案内容及对应资源的版本。`ChangeSetApprovalService` 处理审批，`ChangeSetApplicationService` 校验版本后将操作交给领域服务。

## 支持的提案

| 类型 | 来源与写入范围 |
| --- | --- |
| `SCRIPT` | `propose_script_change` 新建章节或完整替换现有章节 |
| `ASSET_EDIT` | `propose_asset_edit` 创建或修改资产、增减章节引用、保存图片项、设置基准图 |
| `PROJECT_EDIT` | `propose_project_edit` 更新项目资料、切换项目阶段或删除章节 |
| `PROJECT_TASK` | 助手通过 `start_project_task` 请求启动章节资产识别，批准后取得 `taskRunId` |
| `IMAGE_GENERATION` | 资产生图任务读取已保存图片设置，批准后入队一张图片 |

从对话启动资产生图时，`start_project_task` 创建生成任务，图片提案由该任务构造。直接在图片编辑器提交时，系统按手动生图授权处理，保留提案和作业记录。

## 审批规则

- 未开启 `autoApplyChanges` 时，提案等待确认。仅开启此项时，可自动应用新增章节和章节资产识别任务。
- 同时开启 `autoApproveRiskyChanges` 后，可在当前运行权限范围内自动应用其他提案。删除章节和修改项目可见范围始终需要明确确认。
- 待审批记录从开放审批起计算有效期，`application.yml` 默认设置为 24 小时。拒绝、过期和取消均不写入提案内容。

## 查询与提交

使用 `GET /api/v1/creative-change-sets` 和 `GET /api/v1/creative-change-sets/{changeSetId}` 获取列表和详情。向 `POST /api/v1/creative-change-sets/{changeSetId}/decision` 提交 `decision` 和 `comment`，决定值为 `APPROVE` 或 `REJECT`。

批准时重新检查资源版本。项目或章节在审批期间已被修改时，返回 `CONFLICTED`，前端应读取最新资料再生成提案。同一决定可重复读取结果，相反决定会产生状态冲突。

## 如何判定完成

普通资料修改在审批事务中应用。图片提案的 `APPLIED` 表示已入队，还需查看图片作业的终态。对话发起的资产识别以 `taskRunId` 对应的任务终态为准。`CreativeChangeSetPanel.tsx` 展示提案，`ProjectTaskApprovalStatus.tsx` 查询已启动任务。
