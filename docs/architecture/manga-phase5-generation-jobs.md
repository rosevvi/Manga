# 资产图片生成作业

## 提交前

`ScriptAssetDrawer.tsx` 调用 `GET /api/v1/generation-jobs/options` 获取图像模型。用户先选模型，再选该模型允许的尺寸。纯文本生图读取 `sizes`，带参考图时读取 `referenceSizes`。`supportsReferences` 与 `maxReferenceImages` 决定参考图入口和数量限制。

生图请求以已保存图片项的 `visualId` 为目标。`GENERATE_ASSET_IMAGE` 任务通过 `AssetImageProposalExecutor` 构造图片提案。批准后，在事务内登记 Job 和单次提交意图，事务外由 `GenerationJobWorker` 调用供应商。当前适配器包括 OpenAI、Agnes、MiniMax、APIMart 与测试用 Fake。

## 状态与恢复

| 状态 | 处理 |
| --- | --- |
| `PENDING_SUBMISSION` | 已入队，等待领取 |
| `SUBMITTING` | 提交已开始，结果尚未明确 |
| `SUBMITTED`、`RUNNING` | 供应商已受理或正在执行，异步供应商可按任务标识查询 |
| `MATERIALIZING` | 正在校验和转存图片，转存重试复用已生成结果 |
| `SUCCEEDED` | 产物已发布，目标图片项已更新 |
| `FAILED`、`CANCELLED` | 明确失败或取消，晚到结果不得重新发布 |
| `UNKNOWN` | 供应商结果不明，保留容量并等待核对，系统不会自动再次提交 |

查询 `GET /api/v1/generation-jobs?projectId=…`，可附加 `runId`、`conversationId`、`beforeId`。单项操作以 `/api/v1/generation-jobs/{jobId}` 为前缀。

- `GET` 读取作业详情，`GET /download` 校验归属并获取下载地址。
- `POST /cancel` 阻止平台发布该作业，已发出的供应商请求可能仍会执行。
- `POST /acknowledge-unknown` 仅在核对供应商订单后提交 `checkedSupplier=true` 和说明 `note`。该操作结束本地等待并释放容量，不触发再次生成。

## 发布与回收

`GenerationJobService` 在文件写入前登记存储位置和执行代次。发布时创建 `CreativeArtifact`，调用 `publishCurrent` 更新目标图片项，标记存储对象已发布，并记录 `ARTIFACT_CREATED` 事件。

图片生成完成后直接展示。用户仍可在资产详情中切换历史版本，或将某个图片项设为该资产的基准图。历史版本接口位于 `/api/v1/projects/{projectId}/studio/visuals/{visualId}`，通过 `GET /candidates` 查看记录，`POST /adopt/{artifactId}` 切换版本。

`GenerationMediaCleanupService` 只处理已登记、过宽限期且符合回收条件的未发布对象。排障时应分别核对 Job、产物和物理对象的状态，避免按图片 URL 批量删除文件。
