import { useCallback, useEffect, useRef, useState } from 'react'
import { decideCreativeChangeSet, getCreativeChangeSet, listCreativeChangeSets } from '@/api/creativeChangeSetApi'
import {
  APPROVAL_DECISION,
  APPROVAL_POLL_MS,
  APPROVAL_SOURCE,
  APPROVAL_STATUS,
  CHANGE_SET_KIND,
  CHANGE_SET_STATUS,
  CHANGE_SET_STATUS_LABEL,
} from '@/constants/changeSet'
import { CREATIVE_OPERATION } from '@/constants/creative'
import { resolveMediaUrl } from '@/api/mediaUrl'
import { scriptDifferences } from './changeSetPreview'
import { formatMediaLabel, videoModeLabel } from './videoMediaReferences'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import { CHAPTER_EXTRACTION_STARTED, creativeTaskName } from './creativeTaskEvents'
import ProjectTaskApprovalStatus from './ProjectTaskApprovalStatus'
import ProjectEditPreview, { projectEditTitle } from './ProjectEditPreview'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Textarea } from '@/components/ui/textarea'

interface CreativeChangeSetPanelProps {
  accessToken: string
  conversationId?: string
  runId?: string
  onDecided?: () => void | Promise<void>
  onRegenerate?: (proposal: any) => void
  onOpenTask?: (runId: string) => void
  wakeSequence?: number
  historyOnly?: boolean
  terminal?: boolean
}

/** 会话和手动任务共用审批面板；差异、评论和最终状态都由服务端恢复。 */
export default function CreativeChangeSetPanel({
  accessToken,
  conversationId,
  runId,
  onDecided,
  onRegenerate,
  onOpenTask,
  wakeSequence = 0,
  historyOnly = false,
  terminal = false,
}: CreativeChangeSetPanelProps) {
  const [proposals, setProposals] = useState<any[]>([])
  const [error, setError] = useState('')
  const [hasMore, setHasMore] = useState(false)
  const [loadingMore, setLoadingMore] = useState(false)
  const scope = useRef(0)
  const version = useRef(0)
  const earlierLoaded = useRef(false)
  const knownStatuses = useRef<Map<string, string>>(new Map())
  const terminalRef = useRef(terminal)
  terminalRef.current = terminal
  const hasPendingRef = useRef(false)

  const refresh = useCallback(async () => {
    const expectedScope = scope.current
    const requestVersion = ++version.current
    const page: any[] = await listCreativeChangeSets(accessToken, { conversationId, runId, beforeId: undefined })
    if (expectedScope !== scope.current || requestVersion !== version.current) return
    setError('')
    for (const proposal of page) {
      const previous = knownStatuses.current.get(proposal.changeSetId)
      if (previous !== CHANGE_SET_STATUS.APPLIED && proposal.status === CHANGE_SET_STATUS.APPLIED) {
        if (proposal.kind === CHANGE_SET_KIND.PROJECT_TASK) {
          if (previous) notifyChapterExtractionStarted(proposal)
        } else if (previous) {
          notifyCreativeProjectChanged(proposal.projectId)
        }
      }
      knownStatuses.current.set(proposal.changeSetId, proposal.status)
    }
    setProposals((current) => {
      const oldest = page.at(-1)?.id
      const previous = oldest ? current.filter((proposal) => proposal.id < oldest) : []
      const merged = [...new Map([...previous, ...page].map((proposal) => [proposal.changeSetId, proposal])).values()]
        .sort((left, right) => right.id - left.id)
      hasPendingRef.current = merged.some((proposal) => proposal.status === CHANGE_SET_STATUS.PENDING)
      return merged
    })
    if (!earlierLoaded.current) setHasMore(page.length === 100)
  }, [accessToken, conversationId, runId])

  useEffect(() => {
    const currentScope = ++scope.current
    earlierLoaded.current = false
    knownStatuses.current = new Map()
    hasPendingRef.current = false
    setProposals([]); setHasMore(false); setError('')
    if (!accessToken || (!conversationId && !runId)) return undefined
    let timer: number | undefined
    const update = async () => {
      try { await refresh() }
      catch (failure) { if (scope.current === currentScope) setError(failure instanceof Error ? failure.message : String(failure)) }
      finally {
        if (
          !historyOnly
          && scope.current === currentScope
          && (!terminalRef.current || hasPendingRef.current)
        ) {
          timer = window.setTimeout(update, APPROVAL_POLL_MS)
        }
      }
    }
    void update()
    return () => { scope.current += 1; window.clearTimeout(timer) }
  }, [accessToken, conversationId, runId, refresh, historyOnly])

  useEffect(() => {
    if (historyOnly || !wakeSequence || !accessToken || !runId) return
    const expected = scope.current
    void refresh().catch((failure: Error) => { if (scope.current === expected) setError(failure.message) })
  }, [accessToken, runId, wakeSequence, refresh, historyOnly])

  const loadMore = async () => {
    const expected = scope.current
    setLoadingMore(true)
    try {
      const page: any[] = await listCreativeChangeSets(accessToken, {
        conversationId, runId, beforeId: proposals.at(-1)?.id,
      })
      if (scope.current !== expected) return
      earlierLoaded.current = true
      setProposals((current) => [...new Map([...current, ...page].map((proposal) => [proposal.changeSetId, proposal])).values()]
        .sort((left, right) => right.id - left.id))
      setHasMore(page.length === 100)
    } catch (failure) {
      if (scope.current === expected) setError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      if (scope.current === expected) setLoadingMore(false)
    }
  }

  const decide = async (proposal: any, decision: string, comment: string) => {
    const expected = scope.current
    const result = await decideCreativeChangeSet(accessToken, proposal.changeSetId, decision, comment)
    if (result.status === APPROVAL_STATUS.APPROVED) {
      if (proposal.kind === CHANGE_SET_KIND.PROJECT_TASK) notifyChapterExtractionStarted(proposal)
      else notifyCreativeProjectChanged(proposal.projectId)
    }
    if (scope.current !== expected) return
    if (result.status === APPROVAL_STATUS.APPROVED) knownStatuses.current.set(proposal.changeSetId, CHANGE_SET_STATUS.APPLIED)
    if (result.status === APPROVAL_STATUS.APPROVED && result.taskRunId) {
      setProposals((current) => current.map((value) => (value.changeSetId === proposal.changeSetId
        ? { ...value, status: CHANGE_SET_STATUS.APPLIED, taskRunId: result.taskRunId }
        : value)))
    }
    const latest = await getCreativeChangeSet(accessToken, proposal.changeSetId)
    if (scope.current !== expected) return
    setProposals((current) => current.map((value) => (value.changeSetId === latest.changeSetId ? latest : value)))
    await refresh()
    if (scope.current === expected) await onDecided?.()
  }

  const visible = historyOnly ? proposals.filter((proposal) => proposal.kind === CHANGE_SET_KIND.PROJECT_TASK) : proposals
  if (!visible.length && !error && !hasMore) return null

  return (
    <section aria-label="AI 变更提案" className="space-y-3 text-xs">
      {visible.map((proposal) => (
        <ProposalCard
          key={proposal.changeSetId}
          proposal={proposal}
          accessToken={accessToken}
          onDecide={decide}
          onRegenerate={onRegenerate}
          onOpenTask={onOpenTask}
        />
      ))}
      {hasMore && (
        <Button variant="secondary" size="sm" onClick={() => { void loadMore() }} disabled={loadingMore}>
          更早提案
        </Button>
      )}
      {error && <p role="alert" className="text-red-300">{error}</p>}
    </section>
  )
}

function notifyChapterExtractionStarted(proposal: any) {
  if (proposal.proposed?.operationType !== CREATIVE_OPERATION.EXTRACT_CHAPTER_ASSETS) return
  window.dispatchEvent(new CustomEvent(CHAPTER_EXTRACTION_STARTED, {
    detail: { projectId: proposal.projectId, chapterId: proposal.proposed.resourceId },
  }))
}

function ProposalCard({
  proposal,
  accessToken,
  onDecide,
  onRegenerate,
  onOpenTask,
}: {
  proposal: any
  accessToken: string
  onDecide: (proposal: any, decision: string, comment: string) => Promise<void>
  onRegenerate?: (proposal: any) => void
  onOpenTask?: (runId: string) => void
}) {
  const [comment, setComment] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  const pending = proposal.status === CHANGE_SET_STATUS.PENDING
  const retryable = [CHANGE_SET_STATUS.CONFLICTED, CHANGE_SET_STATUS.REJECTED, CHANGE_SET_STATUS.EXPIRED].includes(proposal.status)

  const decide = async (decision: string) => {
    setBusy(true); setError('')
    try { await onDecide(proposal, decision, comment) }
    catch (failure) { setError(failure instanceof Error ? failure.message : String(failure)) }
    finally { setBusy(false) }
  }

  const video = proposal.kind === CHANGE_SET_KIND.VIDEO_GENERATION
  const media = video || proposal.kind === CHANGE_SET_KIND.IMAGE_GENERATION
  const directMedia = media && proposal.status === CHANGE_SET_STATUS.APPLIED
    && proposal.approvalSource === APPROVAL_SOURCE.DIRECT_MEDIA
  const directStoryboard = proposal.kind === CHANGE_SET_KIND.STORYBOARD
    && proposal.status === CHANGE_SET_STATUS.APPLIED
    && proposal.approvalSource === APPROVAL_SOURCE.DIRECT_STORYBOARD
  const directSystem = directMedia || directStoryboard
  const projectTask = proposal.kind === CHANGE_SET_KIND.PROJECT_TASK
  const projectEdit = proposal.kind === CHANGE_SET_KIND.PROJECT_EDIT || proposal.kind === CHANGE_SET_KIND.ASSET_EDIT
  const assetExtraction = projectTask && proposal.proposed.operationType === CREATIVE_OPERATION.EXTRACT_CHAPTER_ASSETS
  const taskName = projectTask ? creativeTaskName({ operationType: proposal.proposed.operationType }) : ''
  const title = projectTask
    ? `${taskName}提案`
    : projectEdit
      ? `${projectEditTitle(proposal.proposed.action)}提案`
      : directMedia
        ? (video ? '视频生成参数' : '图片生成参数')
        : media
          ? (video ? '视频生成提案' : '图片生成提案')
          : proposal.kind === CHANGE_SET_KIND.SCRIPT
            ? (proposal.chapterId ? '章节改写提案' : '新章节提案')
            : directStoryboard
              ? '分镜草稿'
              : '分镜草稿提案'

  let status = (CHANGE_SET_STATUS_LABEL as Record<string, string>)[proposal.status] || proposal.status
  if (proposal.status === CHANGE_SET_STATUS.APPLIED) {
    if (projectTask) status = '已批准'
    else if (directMedia) status = '已提交生成'
    else if (directStoryboard) status = '已自动保存'
    else if (media) status = '已批准，请查看生成作业'
  }

  return (
    <article className="space-y-3 rounded-xl border border-white/[0.1] bg-[#141418] p-3.5">
      <header className="flex flex-wrap items-center justify-between gap-2 border-b border-white/[0.07] pb-2.5">
        <strong className="text-[13px] font-semibold text-zinc-100">{title}</strong>
        <Badge variant={proposal.status === CHANGE_SET_STATUS.APPLIED ? 'success' : pending ? 'warning' : 'secondary'}>
          {status}
        </Badge>
      </header>

      {projectTask ? (
        <div className="space-y-2 text-zinc-300">
          <p>{assetExtraction ? '目标章节' : '目标资源'} {proposal.proposed.chapterTitle || `#${proposal.proposed.resourceId}`}</p>
          {pending && (
            <p className="text-zinc-400">
              {assetExtraction ? '批准后，识别本章的角色、场景和道具，保存到项目并关联本章。' : `批准后启动${taskName}。`}
            </p>
          )}
          {proposal.taskRunId && (
            <ProjectTaskApprovalStatus
              key={proposal.taskRunId}
              accessToken={accessToken}
              taskRunId={proposal.taskRunId}
              projectId={proposal.projectId}
              onOpenTask={onOpenTask}
            />
          )}
        </div>
      ) : projectEdit ? (
        <ProjectEditPreview proposed={proposal.proposed} before={proposal.before} />
      ) : proposal.kind === CHANGE_SET_KIND.SCRIPT ? (
        <div className="space-y-2">
          {scriptDifferences(proposal.before, proposal.proposed).map((difference: any) => (
            <details key={difference.field} open={difference.changed} className="rounded-lg border border-white/[0.08] bg-[#101013] p-2.5">
              <summary className="cursor-pointer font-medium text-zinc-200">
                {difference.label} · {difference.changed ? '有变化' : '无变化'}
              </summary>
              <div className="mt-2 grid grid-cols-1 gap-2 sm:grid-cols-2">
                <div>
                  <small className="text-[10px] text-zinc-500">修改前</small>
                  <pre className="mt-1 overflow-x-auto whitespace-pre-wrap rounded-lg bg-black/40 p-2 text-zinc-400">
                    {difference.previous || '（空）'}
                  </pre>
                </div>
                <div>
                  <small className="text-[10px] text-zinc-500">批准后</small>
                  <pre className="mt-1 overflow-x-auto whitespace-pre-wrap rounded-lg bg-[#16161b] p-2 text-zinc-100">
                    {difference.next || '（空）'}
                  </pre>
                </div>
              </div>
            </details>
          ))}
        </div>
      ) : media ? (
        <div className="space-y-2.5 text-zinc-300">
          <dl className="grid grid-cols-1 gap-1.5 rounded-lg border border-white/[0.07] bg-[#101013] p-2.5 sm:grid-cols-2">
            <div>
              <dt className="text-[10px] text-zinc-500">{proposal.proposed.shotId == null ? '生成对象' : '目标镜头'}</dt>
              <dd>{proposal.proposed.shotId == null ? '项目资产图片' : `#${proposal.proposed.shotId} · ${proposal.before?.title}`}</dd>
            </div>
            <div>
              <dt className="text-[10px] text-zinc-500">供应商 / 模型</dt>
              <dd>{video ? 'Agnes' : proposal.proposed.provider} / {proposal.proposed.model}</dd>
            </div>
            <div>
              <dt className="text-[10px] text-zinc-500">配置</dt>
              <dd>{proposal.proposed.configId ? `#${proposal.proposed.configId}` : '流程模拟器'}</dd>
            </div>
            <div>
              <dt className="text-[10px] text-zinc-500">输出</dt>
              <dd>
                {video
                  ? `720P · ${proposal.proposed.aspectRatio} · ${proposal.proposed.seconds} 秒`
                  : `${proposal.proposed.width} × ${proposal.proposed.height} · 1 张 PNG`}
              </dd>
            </div>
            {video && (
              <div>
                <dt className="text-[10px] text-zinc-500">生成模式</dt>
                <dd>
                  {videoModeLabel(
                    proposal.proposed.mode
                    || (proposal.proposed.firstFrameImage || proposal.proposed.lastFrameImage
                      ? 'KEYFRAME'
                      : (proposal.proposed.referenceImages?.length || proposal.proposed.referenceAudios?.length)
                        ? 'REFERENCE'
                        : 'TEXT'),
                  )}
                </dd>
              </div>
            )}
            {proposal.proposed.configSnapshot?.baseUrl && (
              <div className="sm:col-span-2">
                <dt className="text-[10px] text-zinc-500">生成端点</dt>
                <dd className="break-all font-mono text-[11px]">{proposal.proposed.configSnapshot.baseUrl}</dd>
              </div>
            )}
          </dl>
          {video && (proposal.proposed.firstFrameImage || proposal.proposed.lastFrameImage) && (
            <div className="space-y-1.5 rounded-lg border border-white/[0.07] bg-[#101013] p-2.5">
              <div className="text-[11px] font-medium text-zinc-200">首尾帧参考</div>
              <div className="grid grid-cols-2 gap-2">
                {proposal.proposed.firstFrameImage && (
                  <div className="space-y-1">
                    <span className="text-[10px] text-zinc-400">首帧图</span>
                    <img
                      src={resolveMediaUrl(proposal.proposed.firstFrameImage)}
                      alt="首帧图"
                      className="aspect-video w-full rounded border border-white/[0.08] object-cover"
                    />
                  </div>
                )}
                {proposal.proposed.lastFrameImage && (
                  <div className="space-y-1">
                    <span className="text-[10px] text-zinc-400">尾帧图</span>
                    <img
                      src={resolveMediaUrl(proposal.proposed.lastFrameImage)}
                      alt="尾帧图"
                      className="aspect-video w-full rounded border border-white/[0.08] object-cover"
                    />
                  </div>
                )}
              </div>
            </div>
          )}
          {video && (proposal.proposed.referenceImages?.length > 0 || proposal.proposed.referenceAudios?.length > 0) && (
            <div className="space-y-2 rounded-lg border border-white/[0.07] bg-[#101013] p-2.5">
              {proposal.proposed.referenceImages?.length > 0 && (
                <div className="space-y-1.5">
                  <div className="text-[11px] font-medium text-zinc-200">
                    普通参考图（{proposal.proposed.referenceImages.length} 张）
                  </div>
                  <div className="grid grid-cols-3 gap-1.5">
                    {proposal.proposed.referenceImages.map((src: string, index: number) => (
                      <div key={`${src}-${index}`} className="space-y-0.5">
                        <span className="font-mono text-[10px] text-zinc-400">{`<Picture ${index + 1}>`}</span>
                        <img
                          src={resolveMediaUrl(src)}
                          alt={`参考图 ${index + 1}`}
                          className="aspect-square w-full rounded border border-white/[0.08] object-cover"
                        />
                      </div>
                    ))}
                  </div>
                </div>
              )}
              {proposal.proposed.referenceAudios?.length > 0 && (
                <div className="space-y-1">
                  <div className="text-[11px] font-medium text-zinc-200">
                    参考音频（{proposal.proposed.referenceAudios.length} 段）
                  </div>
                  <ul className="space-y-1">
                    {proposal.proposed.referenceAudios.map((src: string, index: number) => (
                      <li key={`${src}-${index}`} className="flex items-center gap-1.5 text-[11px] text-zinc-300">
                        <span className="rounded bg-white/[0.08] px-1.5 py-0.5 font-mono text-[10px]">
                          {`<Audio ${index + 1}>`}
                        </span>
                        <span className="truncate">{formatMediaLabel(src, `音频 ${index + 1}`)}</span>
                      </li>
                    ))}
                  </ul>
                </div>
              )}
            </div>
          )}
          <p className="text-zinc-400">批准后提交生成。已提交的作业可能无法远程取消。</p>
          <details open className="rounded-lg border border-white/[0.07] bg-[#101013] p-2.5">
            <summary className="cursor-pointer font-medium text-zinc-200">批准的画面提示词</summary>
            <pre className="mt-1.5 whitespace-pre-wrap text-zinc-200">{proposal.proposed.prompt}</pre>
          </details>
          <p className="text-zinc-400">
            {video
              ? '生成结果将在任务内提供播放和下载。'
              : proposal.proposed.shotId == null
                ? '生成成功后，图片会更新到剧本页对应的资产。'
                : '生成完成后，可在这条任务里预览并设为分镜参考图。'}
          </p>
        </div>
      ) : (
        <div className="space-y-2 text-zinc-300">
          <p>保留已有 {proposal.before?.length || 0} 个镜头，追加 {proposal.proposed.shots.length} 个草稿。</p>
          {proposal.proposed.shots.map((shot: any, index: number) => (
            <details key={index} open={index === 0} className="rounded-lg border border-white/[0.07] bg-[#101013] p-2.5">
              <summary className="cursor-pointer font-medium text-zinc-100">新增 {index + 1} · {shot.title}</summary>
              <dl className="mt-2 grid grid-cols-1 gap-1.5 sm:grid-cols-2">
                {Object.entries({
                  场景: shot.sceneName, 景别: shot.shotType, 运镜: shot.cameraMovement, 时长: shot.durationSeconds,
                  画面: shot.content, 对白: shot.dialogue, 音效: shot.soundEffect, 备注: shot.notes,
                }).map(([label, value]) => (
                  <div key={label}>
                    <dt className="text-[10px] text-zinc-500">{label}</dt>
                    <dd className="text-zinc-200">{value ?? '（空）'}</dd>
                  </div>
                ))}
              </dl>
            </details>
          ))}
        </div>
      )}

      {pending && (
        <div className="space-y-2.5 rounded-xl border border-white/[0.1] bg-[#101013] p-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <strong className="text-zinc-100">
              {projectTask ? `要启动${taskName}吗？` : media ? '要按以上参数开始生成吗？' : '要将以上提案应用到项目吗？'}
            </strong>
            <small className="text-[11px] text-zinc-500">审批截止 {proposal.expiresAt?.replace('T', ' ')}</small>
          </div>
          <details className="text-zinc-400">
            <summary className="cursor-pointer hover:text-zinc-200">添加审批评论</summary>
            <Textarea
              aria-label="审批评论"
              maxLength={2000}
              rows={2}
              value={comment}
              onChange={(event) => setComment(event.target.value)}
              disabled={busy}
              className="mt-2"
            />
          </details>
          <div className="flex flex-wrap gap-2">
            <Button variant="secondary" size="sm" disabled={busy} onClick={() => { void decide(APPROVAL_DECISION.REJECT) }}>
              不执行
            </Button>
            <Button size="sm" disabled={busy} onClick={() => { void decide(APPROVAL_DECISION.APPROVE) }}>
              {busy
                ? '处理中…'
                : projectTask
                  ? (assetExtraction ? '确认并识别' : '确认并启动')
                  : media
                    ? '确认并生成'
                    : '确认并应用'}
            </Button>
          </div>
        </div>
      )}

      {proposal.status === CHANGE_SET_STATUS.CONFLICTED && (
        <p role="alert" className="text-amber-300">
          {projectTask
            ? '项目或章节已经变化，请基于最新内容重新发起任务。'
            : '项目、章节或生成配置已经变化，本提案没有应用。请基于最新内容重新生成。'}
        </p>
      )}
      {!projectTask && !projectEdit && retryable && onRegenerate && (
        <Button variant="secondary" size="sm" onClick={() => onRegenerate(proposal)}>
          基于最新内容重新生成
        </Button>
      )}
      {!directSystem && proposal.comment && <p className="text-zinc-400">审批评论：{proposal.comment}</p>}
      {!directSystem && proposal.decidedBy && (
        <small className="block text-[11px] text-zinc-500">
          审批人 #{proposal.decidedBy} · {proposal.decidedAt?.replace('T', ' ')}
        </small>
      )}
      <details className="text-[11px] text-zinc-500">
        <summary className="cursor-pointer hover:text-zinc-300">来源记录</summary>
        <small className="mt-1 block font-mono text-[10px]">
          Run：{proposal.runId}<br />
          Step：{proposal.stepId}<br />
          提案：{proposal.changeSetId}<br />
          基础项目版本：{proposal.baseProjectRevision}
          {proposal.baseChapterRevision != null && <> · 章节版本：{proposal.baseChapterRevision}</>}
        </small>
      </details>
      {error && <p role="alert" className="text-red-300">{error}</p>}
    </article>
  )
}
