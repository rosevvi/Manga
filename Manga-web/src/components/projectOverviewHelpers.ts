import { CHAPTER_ASSET_CATEGORY } from '@/constants/project'
import type {
  ProjectAssetKind,
  ProjectOverviewAssetItem,
  ProjectOverviewSnapshot,
} from '@/types/project'

export type OverviewActionId =
  | 'open-approval'
  | 'import-script'
  | 'new-chapter'
  | 'parse-script'
  | 'open-first-chapter'
  | 'complete-assets'
  | 'generate-first-storyboard'
  | 'open-storyboard'
  | 'open-video'

export interface OverviewNextStep {
  tone: 'amber' | 'default' | 'success'
  title: string
  description: string
  primaryLabel: string
  primaryAction: OverviewActionId
  secondaryLabel?: string
  secondaryAction?: OverviewActionId
  targetRunId?: string
  targetChapterId?: number
  targetAsset?: ProjectOverviewAssetItem
}

/** 将字数格式化为紧凑中文展示。 */
export function formatWordCount(count: number): string {
  const safe = Math.max(0, Math.round(count || 0))
  if (safe >= 10000) {
    return `${(safe / 10000).toFixed(1).replace(/\.0$/, '')} 万字`
  }
  return `${safe.toLocaleString('zh-CN')} 字`
}

/** 将分镜秒数格式化为影视工作台常见时长。 */
export function formatDuration(seconds: number): string {
  const safe = Math.max(0, Math.round(seconds || 0))
  if (safe === 0) return '0 秒'
  if (safe < 60) return `${safe} 秒`
  const mins = Math.floor(safe / 60)
  const secs = safe % 60
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`
}

/** 后端资产枚举与章节资产目录标签键的映射。 */
export function assetCategoryQueryValue(kind?: ProjectAssetKind | null): string {
  if (kind === 'SCENE') return CHAPTER_ASSET_CATEGORY.SCENE
  if (kind === 'PROP') return CHAPTER_ASSET_CATEGORY.PROP
  return CHAPTER_ASSET_CATEGORY.CHARACTER
}

export function assetKindLabel(kind?: ProjectAssetKind | null): string {
  if (kind === 'CHARACTER') return '角色'
  if (kind === 'SCENE') return '场景'
  if (kind === 'PROP') return '道具'
  return '资产'
}

export function outputKindLabel(
  outputKind: string,
  assetKind?: ProjectAssetKind | null,
): string {
  if (outputKind === 'SHOT_VIDEO') return '镜头视频'
  if (outputKind === 'SHOT_IMAGE') return '分镜图'
  if (assetKind === 'CHARACTER') return '角色定妆'
  if (assetKind === 'SCENE') return '场景设定'
  if (assetKind === 'PROP') return '道具设定'
  return '资产图片'
}

/** 根据项目真实管线状态和待办情况推导唯一最值得推进的下一步动作。 */
export function resolveNextBestAction(overview: ProjectOverviewSnapshot): OverviewNextStep {
  const { pipeline, attention, assets, chapters, scriptAnalysis } = overview
  const pendingRun = attention.runs.find((run) => run.hasPendingApproval)

  if (attention.pendingApprovalCount > 0) {
    return {
      tone: 'amber',
      title: `有 ${attention.pendingApprovalCount} 项 AI 提案等待审批`,
      description: 'AI 已生成可预览的变更或媒体提交提案，确认批准后才会应用到项目。',
      primaryLabel: '前往审批',
      primaryAction: 'open-approval',
      targetRunId: pendingRun?.runId,
    }
  }

  if (!pipeline.hasScript || pipeline.chapterCount === 0) {
    return {
      tone: 'default',
      title: '先建立你的故事剧本',
      description: '导入 TXT / Markdown 剧本或手动写下第一章，系统会自动拆解角色、场景与道具。',
      primaryLabel: '新增第一章',
      primaryAction: 'new-chapter',
      secondaryLabel: '导入剧本',
      secondaryAction: 'import-script',
    }
  }

  const parsingNow = ['QUEUED', 'ACTIVE'].includes(scriptAnalysis?.latestRun?.status ?? '')
  const firstChapter = chapters[0]

  if (!pipeline.scriptAnalyzed && !parsingNow) {
    return {
      tone: 'default',
      title: `已导入 ${pipeline.chapterCount} 章（${formatWordCount(pipeline.totalWordCount)}），建议先做全本解析`,
      description: '通过 AI 梳理故事主线、人物关系与改编节奏，后续生成资产和分镜会更连贯。',
      primaryLabel: '解析全本剧本',
      primaryAction: 'parse-script',
      secondaryLabel: firstChapter ? `进入《${firstChapter.title}》` : '进入剧本',
      secondaryAction: 'open-first-chapter',
      targetChapterId: firstChapter?.id,
    }
  }

  const pendingAsset = assets.items.find((item) => !item.previewUrl && !item.generating)
  if (pipeline.totalAssetCount > 0 && pipeline.assetReadyCount < pipeline.totalAssetCount && pendingAsset) {
    const missing = pipeline.totalAssetCount - pipeline.assetReadyCount
    return {
      tone: 'default',
      title: `还有 ${missing} 项视觉资产待定妆`,
      description: '先为主要角色、核心场景和关键道具确立基准图，能显著提升分镜画面一致性。',
      primaryLabel: `去定妆「${pendingAsset.displayName}」`,
      primaryAction: 'complete-assets',
      targetAsset: pendingAsset,
      targetChapterId: pendingAsset.firstChapterId ?? firstChapter?.id,
    }
  }

  if (pipeline.shotCount === 0 && firstChapter) {
    return {
      tone: 'default',
      title: '剧本与基础设定已就绪，开始生成首批分镜',
      description: `可以直接为《${firstChapter.title}》生成分镜提案，确认后再逐镜精修画面与对白。`,
      primaryLabel: `为《${firstChapter.title}》生成分镜`,
      primaryAction: 'generate-first-storyboard',
      secondaryLabel: '进入分镜工作台',
      secondaryAction: 'open-storyboard',
      targetChapterId: firstChapter.id,
    }
  }

  if (pipeline.shotCount > 0 && pipeline.shotWithVideoCount < pipeline.shotCount) {
    const remaining = pipeline.shotCount - pipeline.shotWithVideoCount
    return {
      tone: 'default',
      title: `已编排 ${pipeline.shotCount} 个镜头（${formatDuration(pipeline.totalDurationSeconds)}），还有 ${remaining} 镜待出视频`,
      description: '前往视频工作台为就绪镜头生成动态视频，或在分镜页补充参考图与提示词。',
      primaryLabel: '进入视频工作台',
      primaryAction: 'open-video',
      secondaryLabel: '查看分镜',
      secondaryAction: 'open-storyboard',
    }
  }

  return {
    tone: 'success',
    title: '全剧核心流程均已跑通',
    description: `共 ${pipeline.chapterCount} 章、${pipeline.shotCount} 个镜头（${formatDuration(pipeline.totalDurationSeconds)}），可随时回看精修或扩写新章节。`,
    primaryLabel: '进入视频工作台',
    primaryAction: 'open-video',
    secondaryLabel: '新增章节',
    secondaryAction: 'new-chapter',
  }
}

export function buildAssetProfileFields(asset: ProjectOverviewAssetItem): Array<[string, string]> {
  const pairs: Array<[string, string | null | undefined]> =
    asset.assetKind === 'CHARACTER'
      ? [
          ['角色定位', asset.roleLabel],
          ['身份背景', asset.identityDescription],
          ['年龄阶段', asset.ageGroup],
          ['外貌特征', asset.appearanceDescription],
          ['服饰穿搭', asset.costumeDescription],
          ['综合概述', asset.overview],
        ]
      : asset.assetKind === 'SCENE'
        ? [
            ['地理位置', asset.locationDescription],
            ['环境风貌', asset.environmentDescription],
            ['光影氛围', asset.lightingDescription],
            ['综合概述', asset.overview],
          ]
        : [
            ['材质工艺', asset.materialDescription],
            ['综合概述', asset.overview],
          ]

  return pairs
    .filter((pair): pair is [string, string] => Boolean(pair[1]?.trim()))
    .map(([label, value]) => [label, value.trim()])
}
