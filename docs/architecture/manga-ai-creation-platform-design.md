# Manga 创作平台架构

项目以章节原文为底稿，支持剧本改编、资产整理和设定图生成。角色、场景与道具属于项目，多个章节可引用同一资产。

## 从导入到设定图

1. 导入章节后保存原文，触发章节资产识别。用户可在章节中编辑资产资料。
2. 用户点击「AI 渲染剧本」时，`ScreenplayService` 读取默认文本模型、章节原文、项目资产名称和改编设置。服务端确认原文未变化后，在一个事务中更新场次与对白，保留原文。
3. 渲染结果包含摘要、动作和台词。忠实原著模式只保留正文中出现的台词。
4. 项目画面媒介控制表现形式。题材风格、世界美术圣经与各资产的设定共同约束图片表现。
5. 用户选择图像模型、尺寸和可用参考图，检查提示词后提交生图。成功后系统更新对应图片项，历史版本可在图片详情中查阅。

## 各入口如何执行

| 业务 | 入口与执行方式 | 结果 |
| --- | --- | --- |
| 读取与渲染剧本 | `StudioController` 调用 `ScreenplayService`，同步返回 `ScriptPart[]` | 原文、场次、对白分别保存 |
| 项目对话与资产识别 | `CreativeRunController` 或导入逻辑受理 Run，`AgentOperationBinding` 选择执行角色 | 会话消息、章节资产及任务记录 |
| 提示词与美术草稿 | `PromptDraftController` 创建任务，按 `runId` 读取结果 | 表单候选或按请求写入的设定 |
| 资产生图 | `AssetImageProposalExecutor` 从已保存图片项构造提案，`GenerationJobWorker` 调用图片供应商 | 生成作业、图片文件和版本记录 |

## 维护索引

前端入口在 `Manga-web/src/components`。后端入口在 `Manga-server/src/main/java/com/manga` 下的 `controller`、`service` 和 `agent` 包，数据库查询在 `Manga-server/src/main/resources/mapper`。

| 关注点 | 说明 |
| --- | --- |
| 页面入口与验收路径 | [工作台与任务中心](manga-creative-workbench-and-task-center.md) |
| 进度、断线回放、取消与重试 | [任务执行与恢复](manga-creative-execution-progress-and-repair.md) |
| 助手可写入的内容和审批规则 | [提案与审批](manga-phase4-changeset-approval.md) |
| 模型能力、供应商状态和图片发布 | [图片生成作业](manga-phase5-generation-jobs.md) |
| 内置角色和版本管理 | [Agent 配置](manga-phase7-versioned-agent-profiles.md) |
| 用量、限流和归档 | [运行监测](manga-phase9-runtime-operations.md) |
