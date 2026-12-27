const ACTION_TITLE: Record<string, string> = {
  CREATE_ASSET: '新建资产',
  UPDATE_ASSET: '修改资产资料',
  ATTACH_ASSET: '关联章节资产',
  DETACH_ASSET: '解除章节资产关联',
  SAVE_VISUAL: '保存资产图片项',
  SET_PRIMARY_VISUAL: '设置资产基准图',
  UPDATE_PROJECT_METADATA: '修改项目资料',
  SET_WORKFLOW_STAGE: '调整项目阶段',
  DELETE_SCRIPT_CHAPTER: '删除剧本章节',
}

const TARGET_LABELS: Record<string, string> = {
  assetId: '资产',
  chapterId: '章节',
  visualId: '图片项',
}

const FIELD_LABELS: Record<string, string> = {
  displayName: '名称', overview: '概述', roleLabel: '角色标签', identityDescription: '身份', ageGroup: '年龄段',
  appearanceDescription: '外貌', costumeDescription: '服饰', locationDescription: '地点', environmentDescription: '环境',
  lightingDescription: '光线', materialDescription: '材质', visualKind: '图片类型', prompt: '提示词', negativePrompt: '负面提示词',
  imageWidth: '宽度', imageHeight: '高度', provider: '供应商', modelConfigId: '生成配置', modelName: '模型', referenceVisualIds: '参考图片项',
  name: '项目名称', description: '项目简介', genre: '作品类型', visualTheme: '题材风格', visibilityScope: '可见范围', status: '状态',
  aspectRatio: '画幅', artStyle: '画面媒介', artStyleDescription: '风格说明', artStyleImagePrompt: '风格提示词', workflowStage: '项目阶段',
  chapterId: '移动到章节', detachChapter: '解除章节关联',
}

const ASSET_LABELS: Record<string, string> = { CHARACTER: '角色', SCENE: '场景', PROP: '道具' }

export function projectEditTitle(action: string): string {
  return ACTION_TITLE[action] || '项目编辑'
}

/** 将精确的待审批字段和目标展示给用户。 */
export default function ProjectEditPreview({ proposed, before }: { proposed: any; before?: any }) {
  const targetName = before?.assetName || before?.title || before?.name
  const fields: Record<string, unknown> = {
    ...proposed.fields,
    ...proposed.visual,
    ...proposed.metadata,
    workflowStage: proposed.workflowStage,
  }
  const values = Object.entries(fields).filter(([key, value]) => FIELD_LABELS[key] && value != null)

  return (
    <div className="space-y-2 text-xs">
      {targetName && <p className="font-medium text-zinc-100">{targetName}</p>}
      <dl className="grid grid-cols-1 gap-1.5 rounded-lg border border-white/[0.07] bg-[#101013] p-2.5 sm:grid-cols-2">
        {proposed.assetKind && (
          <div>
            <dt className="text-[10px] text-zinc-500">资产类型</dt>
            <dd className="text-zinc-200">{ASSET_LABELS[proposed.assetKind]}</dd>
          </div>
        )}
        {Object.entries(TARGET_LABELS)
          .filter(([key]) => proposed[key] != null)
          .map(([key, label]) => (
            <div key={key}>
              <dt className="text-[10px] text-zinc-500">{label}</dt>
              <dd className="font-mono text-zinc-200">{`#${proposed[key]}`}</dd>
            </div>
          ))}
        {values.map(([key, value]) => (
          <div key={key} className="min-w-0">
            <dt className="text-[10px] text-zinc-500">{FIELD_LABELS[key]}</dt>
            <dd className="break-words text-zinc-200">
              {Array.isArray(value)
                ? value.map((id) => `#${id}`).join('、') || '清空'
                : typeof value === 'boolean'
                  ? (value ? '是' : '否')
                  : value === ''
                    ? '清空'
                    : String(value)}
            </dd>
          </div>
        ))}
      </dl>
    </div>
  )
}
