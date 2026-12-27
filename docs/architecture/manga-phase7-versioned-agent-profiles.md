# 内置 Agent 与版本发布

业务身份由 `AgentProfileKey` 固定，`AgentOperationBinding` 将任务绑定到对应角色。管理员在已有身份下维护版本。

| 身份 | 操作 | 允许范围 |
| --- | --- | --- |
| `manga_director` | `ASSISTANT_CHAT` | 项目管理助手，可读项目、查询任务、提出变更和调用允许的业务工具 |
| `chapter_asset_extractor` | `EXTRACT_CHAPTER_ASSETS` | 读取章节与资产目录，登记角色、场景和道具 |
| `prompt_designer` | `GENERATE_PROMPT_DRAFT` | 根据表单上下文起草提示词 |
| `asset_concept_designer` | `ENHANCE_ASSET_CONCEPT`、`GENERATE_WORLD_BIBLE` | 深化美术设定，生成或更新世界美术圣经 |

剧本渲染由 `ScreenplayService` 直接调用默认文本模型。资产生图由独立的图片作业执行。

## 配置约束

`AgentProfileDefinitionValidator` 校验身份和角色一致性，以及能力白名单、权限和模型选择策略。

- 项目管理助手最高权限为 `PROPOSE_CHANGES`，模型策略可选择用户默认或用户可选。
- 章节资产识别师使用 `AUTOMATION` 和用户默认模型，固定使用 `read_chapter_asset_context`、`register_chapter_assets`。
- 提示词设计师和美术概念设计师使用用户默认模型。两者均为单轮只读任务，`maxTurns` 为 1，能力列表为空。业务服务负责处理模型结果。

## 管理操作

管理员接口前缀为 `/api/v1/admin/agent-profiles`。页面入口为 `AdminAgentProfiles.tsx`。

1. `GET /{key}` 读取角色详情，`GET /{key}/versions/{version}` 查看指定版本。
2. `POST /{key}/versions` 创建草稿，`PUT /{key}/versions/{version}` 更新草稿。提交当前 `expectedRevision`，遇到冲突先刷新再比较差异。
3. 支持沙箱测试的角色可调用版本路径下的 `POST /preview` 校验并预览模型、能力、轮数上限及指纹。`POST /test` 才会实际发起只读模型测试。测试要求配置启用且版本指纹匹配。
4. 通过版本路径下的 `POST /publish` 发布，或用 `POST /rollback` 切换到已有发布版本。后续任务使用新的生效版本，已受理的运行按冻结的执行配置恢复。
5. `POST /{key}/enabled` 更新启用状态，`GET /{key}/audits` 检查版本操作记录。

能力目录来自 `GET /capabilities`。管理员通过 `/api/v1/admin/agent-capabilities/{name}/schema` 读取和更新现有能力的输入定义。普通用户的对话模型选项来自 `GET /api/v1/agent-profiles/model-options`。
