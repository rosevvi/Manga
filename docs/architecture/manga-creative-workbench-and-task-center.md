# 工作台与任务中心

## 项目页面

项目概览汇总章节、资产准备进度和待关注任务。剧本工作区提供章节目录、剧本阅读编辑区和资产区。

| 入口 | 行为 |
| --- | --- |
| 导入章节 | 保存原文后触发资产识别，可从剧本页重新识别 |
| 概览 | 优先显示渲染摘要，没有渲染结果时显示章节资料 |
| 原文 | 编辑正文，保存时提交章节版本，冲突后读取最新内容 |
| 模型渲染 | 手动点击「AI 渲染剧本」后直接展示按场划分的动作和对白 |
| 章节资产 | 维护角色、场景和道具，在图片详情选择模型、尺寸及参考图 |
| 分镜 | 只保留可切换的空白页签 |

剧本接口位于 `/api/v1/projects/{projectId}/studio`。`GET /screenplays/{chapterId}` 读取已存场次，`POST /screenplays/{chapterId}/render` 同步返回新场次。`GET` 和 `PUT /drafts/adaptation` 读取和保存改编方式与附加要求。重复打开剧本页只读取结果。

## 项目助手与任务中心

`MangaAssistant.tsx` 区分对话和项目任务。对话展示用户输入、助手回复、工具记录和审批卡片。项目任务显示运行状态、关联任务、错误摘要与可执行操作。

以下接口均以 `/api/v1` 为前缀。

| 请求 | 用途 |
| --- | --- |
| `GET /creative-conversations` | 查询会话列表 |
| `GET /creative-conversations/{conversationId}/messages` | 加载会话消息和活动任务 |
| `POST /creative-runs` | 提交对话或手动任务 |
| `GET /creative-runs?projectId=…&beforeId=…` | 分页读取项目任务 |
| `GET /creative-runs/activity` | 查询当前账号是否有运行中的任务 |
| `POST /projects/{projectId}/prompt-drafts` | 为编辑器起草单个字段 |
| `GET /projects/{projectId}/prompt-drafts/{runId}` | 读取草稿状态和结果 |

提示词编辑器在空白且未被继续修改的字段中直接填入结果。已有内容时保留原文，用户可对照建议后选择应用。资产设定优化和提示词起草分别处理，保存结果以接口响应为准。

## 隔离回归

从 `Manga-web` 运行以下命令。浏览器测试使用测试进程内的 HTTP 模拟接口和临时 Vite 端口，默认使用 Edge。可通过 `MANGA_BROWSER_EXECUTABLE` 指定本机浏览器可执行文件。

```sh
npm run typecheck
npm test
npm run build
npm run test:browser
```

浏览器用例覆盖对话回放、任务审批、原文编辑、手动渲染、空白页签切换、模型与尺寸联动、已有提示词的保留与应用。真实模型效果和实际存储写入需通过真实服务单独验证。
