import { CHANGE_SET_KIND, CHANGE_SET_STATUS } from '@/constants/changeSet'
import { CREATIVE_OPERATION } from '@/constants/creative'
import { creativeTaskName } from './creativeTaskEvents'
import { projectEditTitle } from './ProjectEditPreview'
import { videoModeLabel } from './videoMediaReferences'

export interface ChangeSetSummaryItem {
  badge: string
  title: string
  meta: string
  statusTone: 'done' | 'pending' | 'failed' | 'muted'
}

export interface TimelineRenderBlock {
  kind: 'ITEM' | 'TOOL_GROUP'
  id: string
  item?: any
  items?: any[]
}

/** 将变更提案投影为紧凑单行“做了什么”摘要（仿 Codex / Antigravity 列表行）。 */
export function summarizeChangeSet(
  proposal: any,
  options?: { mediaFailed?: boolean },
): ChangeSetSummaryItem {
  const isMediaKind =
    proposal?.kind === CHANGE_SET_KIND.VIDEO_GENERATION
    || proposal?.kind === CHANGE_SET_KIND.IMAGE_GENERATION
  const statusTone = options?.mediaFailed && isMediaKind && proposal?.status === CHANGE_SET_STATUS.APPLIED
    ? 'failed'
    : resolveStatusTone(proposal?.status)
  const proposed = proposal?.proposed ?? {}
  const before = proposal?.before

  if (proposal?.kind === CHANGE_SET_KIND.VIDEO_GENERATION) {
    const mode = proposed.mode
      || (proposed.firstFrameImage || proposed.lastFrameImage
        ? 'KEYFRAME'
        : (proposed.referenceImages?.length || proposed.referenceAudios?.length)
          ? 'REFERENCE'
          : 'TEXT')
    const parts = [
      '生成镜头视频',
      proposed.aspectRatio,
      proposed.seconds ? `${proposed.seconds}秒` : null,
      mode !== 'TEXT' ? videoModeLabel(mode) : null,
    ].filter(Boolean)
    const metaParts = [
      before?.title || (proposed.shotId != null ? `镜头 #${proposed.shotId}` : null),
      proposed.model || null,
    ].filter(Boolean)
    return {
      badge: '视频',
      title: parts.join(' · '),
      meta: metaParts.join(' · '),
      statusTone,
    }
  }

  if (proposal?.kind === CHANGE_SET_KIND.IMAGE_GENERATION) {
    const isAsset = proposed.shotId == null
    const size = proposed.width && proposed.height ? `${proposed.width}×${proposed.height}` : null
    const title = [isAsset ? '生成资产图片' : '生成镜头图片', size].filter(Boolean).join(' · ')
    const meta = [
      before?.title || (isAsset ? '项目资产' : `镜头 #${proposed.shotId}`),
      proposed.model || null,
    ].filter(Boolean).join(' · ')
    return {
      badge: '图片',
      title,
      meta,
      statusTone,
    }
  }

  if (proposal?.kind === CHANGE_SET_KIND.STORYBOARD) {
    const count = Array.isArray(proposed.shots) ? proposed.shots.length : 0
    return {
      badge: '分镜',
      title: count > 0 ? `新增并保存 ${count} 个分镜镜头` : '保存章节分镜',
      meta: proposal.chapterId != null ? `章节 #${proposal.chapterId}` : '分镜',
      statusTone,
    }
  }

  if (proposal?.kind === CHANGE_SET_KIND.SCRIPT) {
    const chapterTitle = proposed.title ? `《${proposed.title}》` : ''
    const isUpdate = proposal.chapterId != null
    const sceneCount = Array.isArray(proposed.scenes) ? proposed.scenes.length : 0
    return {
      badge: '剧本',
      title: `${isUpdate ? '更新章节' : '新建章节'}${chapterTitle}`,
      meta: sceneCount > 0 ? `${sceneCount} 个场次` : '剧本',
      statusTone,
    }
  }

  if (proposal?.kind === CHANGE_SET_KIND.ASSET_EDIT || proposal?.kind === CHANGE_SET_KIND.PROJECT_EDIT) {
    const isAsset = proposal.kind === CHANGE_SET_KIND.ASSET_EDIT
    const targetName = before?.assetName || before?.title || before?.name || proposed.fields?.displayName || ''
    const actionLabel = projectEditTitle(proposed.action)
    return {
      badge: isAsset ? '资产' : '项目',
      title: targetName ? `${actionLabel} · ${targetName}` : actionLabel,
      meta: isAsset ? '资产设定' : '项目配置',
      statusTone,
    }
  }

  if (proposal?.kind === CHANGE_SET_KIND.PROJECT_TASK) {
    const opName = creativeTaskName({ operationType: proposed.operationType })
    const meta = proposed.chapterTitle || (proposed.resourceId != null ? `#${proposed.resourceId}` : '')
    return {
      badge: '任务',
      title: opName,
      meta,
      statusTone,
    }
  }

  return {
    badge: '操作',
    title: '项目变更',
    meta: '',
    statusTone,
  }
}

function resolveStatusTone(status?: string): ChangeSetSummaryItem['statusTone'] {
  if (status === CHANGE_SET_STATUS.APPLIED) return 'done'
  if (status === CHANGE_SET_STATUS.PENDING) return 'pending'
  if (status === CHANGE_SET_STATUS.CONFLICTED || status === CHANGE_SET_STATUS.REJECTED) return 'failed'
  return 'muted'
}

/** 将对话时间线中相邻的工具调用合并为紧凑折叠组，避免多条工具卡片堆叠刷屏。 */
export function groupTimelineRows(items: any[]): TimelineRenderBlock[] {
  const blocks: TimelineRenderBlock[] = []
  for (const item of items) {
    const isTool = typeof item?.type === 'string' && item.type.startsWith('TOOL_')
    if (!isTool) {
      blocks.push({ kind: 'ITEM', id: item.id, item })
      continue
    }
    const previous = blocks.at(-1)
    if (previous?.kind === 'TOOL_GROUP' && previous.items) {
      previous.items.push(item)
    } else {
      blocks.push({ kind: 'TOOL_GROUP', id: `tool-group:${item.id}`, items: [item] })
    }
  }
  return blocks
}

/** 判断某次 Run 是否属于直接输出图片或视频的媒体生成任务。 */
export function resolveRunMediaKind(operationType?: string | null): 'IMAGE' | 'VIDEO' | null {
  if (operationType === CREATIVE_OPERATION.GENERATE_SHOT_VIDEO) return 'VIDEO'
  if (
    operationType === CREATIVE_OPERATION.GENERATE_SHOT_IMAGE
    || operationType === CREATIVE_OPERATION.GENERATE_ASSET_IMAGE
  ) {
    return 'IMAGE'
  }
  return null
}

/** 将媒体作业状态映射为简洁直观的视觉提示文案。 */
export function mediaJobLoadingLabel(
  kind: 'IMAGE' | 'VIDEO',
  status?: string | null,
  progress?: number | null,
): string {
  const hasProgress = typeof progress === 'number' && Number.isFinite(progress) && progress > 0
  if (kind === 'VIDEO') {
    if (status === 'MATERIALIZING') return '正在保存视频...'
    if (status === 'RUNNING' || status === 'SUBMITTED') {
      return hasProgress ? `生成中 ${Math.min(99, Math.round(progress))}%...` : '生成中...'
    }
    return '排队中...'
  }
  if (status === 'MATERIALIZING') return '正在保存图像'
  if (status === 'QUEUED' || status === 'SUBMITTING') return '正在排队创建图像'
  return '正在创建图像'
}

/** 判断作业级错误是否已由外层 Run 错误横幅展示，避免同条错误信息上下重复出现。 */
export function isDuplicateRunError(
  jobError?: string | null,
  runError?: string | null,
): boolean {
  const left = jobError?.trim() || ''
  const right = runError?.trim() || ''
  return Boolean(left && right && left === right)
}

/** 判断一条 Creative Run 是否允许通过重试接口重新发起。 */
export function isRetryableCreativeRun(
  run?: { status?: string | null; operationType?: string | null } | null,
): boolean {
  if (!run?.status) return false
  if (run.status !== 'FAILED' && run.status !== 'CANCELLED') return false
  return run.operationType !== CREATIVE_OPERATION.GENERATE_PROMPT_DRAFT
    && run.operationType !== CREATIVE_OPERATION.GENERATE_SHOT_STAGING
    && run.operationType !== CREATIVE_OPERATION.ENHANCE_ASSET_CONCEPT
}
