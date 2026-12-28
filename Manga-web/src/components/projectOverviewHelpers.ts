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
  | 'open-first-chapter'
  | 'storyboard'
  | 'complete-assets'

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

/** 根据项目真实管线状态和待办情况推导唯一最值得推进的下一步动作。 */
export function resolveNextBestAction(overview: ProjectOverviewSnapshot): OverviewNextStep {
  const { pipeline, attention, assets, chapters } = overview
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
      description: '导入 TXT / Markdown 或写下第一章，系统会自动优化剧本、识别资产并补充视觉设定。',
      primaryLabel: '新增第一章',
      primaryAction: 'new-chapter',
      secondaryLabel: '导入剧本',
      secondaryAction: 'import-script',
    }
  }

  const { boards } = overview
  if (boards.active > 0 || boards.chapters > 0) {
    const done = boards.chapters === pipeline.chapterCount && boards.scripts === boards.beats && !boards.active
    return {
      tone: done ? 'success' : 'default',
      title: boards.active ? '分镜工作台正在制作' : done ? '整部作品的导演脚本已完成' : '继续制作分镜与导演脚本',
      description: '已规划 ' + boards.chapters + ' 章，完成 ' + boards.scripts + '/' + boards.beats + ' 段导演脚本。',
      primaryLabel: done ? '查看导演脚本' : '进入分镜',
      primaryAction: 'storyboard',
      secondaryLabel: '新增章节',
      secondaryAction: 'new-chapter',
    }
  }

  const firstChapter = chapters[0]
  const pendingAsset = assets.items.find((item) => !item.previewUrl && !item.generating)
  if (pipeline.totalAssetCount > 0 && pipeline.assetReadyCount < pipeline.totalAssetCount && pendingAsset) {
    const missing = pipeline.totalAssetCount - pipeline.assetReadyCount
    return {
      tone: 'default',
      title: `还有 ${missing} 项视觉资产待定妆`,
      description: '为角色、场景和道具生成设定图，选定基准图。',
      primaryLabel: `去定妆「${pendingAsset.displayName}」`,
      primaryAction: 'complete-assets',
      secondaryLabel: '进入分镜',
      secondaryAction: 'storyboard',
      targetAsset: pendingAsset,
      targetChapterId: pendingAsset.firstChapterId ?? firstChapter?.id,
    }
  }

  return {
    tone: 'default',
    title: '剧本已导入',
    description: '首稿完成后自动识别资产并补充视觉设定。进入章节查看进度，按需生成图片。',
    primaryLabel: firstChapter ? '进入《' + firstChapter.title + '》' : '进入剧本',
    primaryAction: 'open-first-chapter',
    targetChapterId: firstChapter?.id,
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
