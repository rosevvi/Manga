# 运行监测与审计归档

## 如何排查一次模型调用

先从任务中心取得 `runId`。管理员运行监测页显示近 24 小时调用状态与已报告的 token、运行状态分布和最近的模型配置门禁记录。

| 请求 | 用途 |
| --- | --- |
| `GET /api/v1/admin/creative-operations` | 管理员监测摘要 |
| `GET /api/v1/admin/creative-operations/runs/{runId}/usage` | 管理员按运行查看模型调用 |
| `GET /api/v1/creative-runs/{runId}/usage` | 用户查询本人运行的调用记录 |
| `POST /api/v1/admin/creative-operations/runs/{runId}/archive` | 创建或复用归档 |
| `GET /api/v1/admin/creative-operations/runs/{runId}/archive` | 校验后读取归档 |

用量查询支持 `beforeId` 分页。`MeteredModelFactory` 对经它发起的请求记录 `callId`、`stepId`、执行代次、模型、配置 ID 和时间。图片作业需要另查[生成作业](manga-phase5-generation-jobs.md)。

- `STARTED` 表示已受理。正常完成、失败和取消分别记为 `SUCCEEDED`、`FAILED`、`CANCELLED`。
- 调用失联或租约超时，恢复扫描将未关闭记录标为 `UNKNOWN`。该标记不会自动重发请求。
- `usageReported=false` 表示供应商没有报告用量，不能按零计算。缓存命中属于输入的一部分，推理 token 属于输出的一部分，汇总时避免重复相加。

## 模型配置保护

`manga.creative.operations` 按模型配置 ID 进行并发控制、分钟限流和熔断。以下是仓库 `application.yml` 的配置值，部署时可用环境变量覆盖部分设置。

| 配置 | 值 | 含义 |
| --- | --- | --- |
| `max-concurrent` | 16 | 同一配置允许的并发调用数 |
| `requests-per-minute` | 120 | 每分钟受理上限 |
| `failure-threshold` | 3 | 连续可重试故障阈值 |
| `circuit-cooldown` | 30 秒 | 熔断冷却期 |
| `idle-timeout` | 2 分钟 | 连续未收到供应商数据的时限 |

发生拒绝时，优先检查对应配置的窗口请求数、连续失败数和熔断截止时间。不同配置即使共用同一供应商账户也会分别计数。

## 归档边界

自动归档默认筛选终态超过 30 天的运行。`CreativeAuditArchiveService` 检查终态事件序号、活动图片作业及会话消息投影进度。归档包含运行、步骤、事件、消息、提案和审批。默认每类最多 10,000 行，正文过大时拒绝在线打包。

重复创建归档会校验并返回已有副本。读取时复核摘要、格式版本和运行标识。归档可能包含用户正文，排障时优先分享 `runId`、`callId` 和脱敏错误类型。
