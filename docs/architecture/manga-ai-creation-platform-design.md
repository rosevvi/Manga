# Manga 创作平台架构

项目以章节原文为底稿，支持剧本改编、资产整理和设定图生成。角色、场景与道具属于项目，多个章节可引用同一资产。

## 从导入到设定图

1. 导入章节后保留原文。剧本解析逐章更新项目故事概述，剧本编剧使用截至本章的上下文生成场次、表演和对白。
2. 优化成功后直接使用新稿。可手动修改、定向优化、恢复历史稿，或明确切换为原文制作。
3. 制作稿就绪后用户可手动识别资产。参阅[剧本制作和版本约定](../agents/story-pipeline.md)。
4. 项目画面媒介决定锁定画风时的首行。世界美术圣经与分类画法可手动维护，图片按编辑器中确认的提示词和所选参考图生成。
5. 用户选择图像模型、尺寸和可用参考图，检查提示词后提交生图。成功后系统更新对应图片项，历史版本可在图片详情中查阅。

## 各入口如何执行

| 业务 | 入口与执行方式 | 结果 |
| --- | --- | --- |
| 剧本解析与编剧 | `StoryController` 查询或提交请求，`StoryProduction` 执行两步模型调用 | 项目概述、分阶段进度、不可变的剧本版本 |
| 项目对话与资产识别 | `CreativeRunController` 受理任务，`AgentOperationBinding` 选择角色 | 会话消息、章节资产及任务记录 |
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
