# 任务执行与恢复

`requestId` 标识一次提交，`runId` 标识受理后的任务，`stepId` 标识执行步骤。同一任务的事件按 `sequence` 排序。`ownerEpoch` 区分同一步骤的不同执行代次，防止旧执行者在失去执行权后继续写入。

| Run 状态 | 含义 |
| --- | --- |
| `QUEUED` | 已受理，等待调度 |
| `ACTIVE` | 存在可执行或正在执行的步骤 |
| `WAITING` | 等待用户审批、图片作业或已启动的项目任务 |
| `CANCEL_REQUESTED` | 已提交停止请求，正在收尾 |
| `COMPLETED`、`FAILED`、`CANCELLED` | 本次任务已结束 |

从 `GET /api/v1/creative-runs/{runId}` 获取状态、起止时间、错误摘要和 `throughSequence`。等待审批时查[提案](manga-phase4-changeset-approval.md)，等待图片时查[作业](manga-phase5-generation-jobs.md)，关联任务通过同一运行路径下的 `GET /children` 读取。

## 实时进度与历史回放

1. `useCreativeRunActivity` 拉取快照和时间线，活动任务同时订阅 `GET /api/v1/creative-runs/{runId}/events`。SSE 支持查询参数 `afterSequence` 和请求头 `Last-Event-ID`，后者格式为 `runId:sequence`，同时提供时查询参数优先。
2. 客户端按序号去重，暂存先到的后续事件。发现缺口时用 `GET /api/v1/creative-runs/{runId}/timeline?afterSequence=0&limit=100` 从已处理的序号之后补拉。
3. 时间线可能跳过不公开的事件。分页按响应的 `throughSequence` 推进，直到 `hasMore` 为假。读取失败时保留已成功处理的游标。
4. 收到终态后停止实时连接，若本地游标落后于运行快照，继续补齐末尾记录。切换任务或关闭详情时清理订阅和定时器。

`creativeTimeline.ts` 合并正文片段与工具调用事件。`conversationTimelineModel.ts` 用相同规则展示历史和实时消息。已有正文事件时不再追加持久化回答。

## 取消与重试

- `POST /api/v1/creative-runs/{runId}/cancel` 请求停止。外部请求可能已提交，需结合图片作业状态判断结果。
- `POST /api/v1/creative-runs/{runId}/retry` 从本人失败或已取消的任务创建新 Run，保留原记录。表单草稿从原编辑器重新发起。
- 图片作业处于 `UNKNOWN` 时先核对供应商订单，避免重复提交。

`Manga-web/test/creativeTimeline.test.js` 覆盖乱序、重复回放、分页失败、工具结果合并和终态收尾。
