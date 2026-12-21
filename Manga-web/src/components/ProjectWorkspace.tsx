import { useCallback, useEffect, useRef, useState, type ChangeEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { BookOpen, FileText, Film, LoaderCircle, Plus, Save, WandSparkles } from 'lucide-react'
import {
  deleteProjectChapter,
  getProjectChapter,
  getProjectWorkspace,
  importProjectChapter,
  importProjectScript,
  saveProjectChapter,
} from '@/api/projectApi'
import { createManualRun } from '@/api/creativeRunApi'
import ProjectOverview from './ProjectOverview'
import ProjectStudioHeader from './ProjectStudioHeader'
import ScriptChapterSource from './ScriptChapterSource'
import ScriptChapterWorkspace from './ScriptChapterWorkspace'
import { CREATIVE_PROJECT_CHANGED, notifyCreativeProjectChanged } from './creativeProjectEvents'
import { openCreativeTask } from './creativeTaskEvents'
import useUnsavedChanges, { useDiscardChangesConfirmation } from './useUnsavedChanges'
import { useWorkspaceConfirm } from './WorkspaceConfirmDialog'
import { REVISION_CONFLICT_CODE } from '@/constants/changeSet'
import { CREATIVE_OPERATION, CREATIVE_PERMISSION, CREATIVE_RESOURCE } from '@/constants/creative'
import { PROJECT_LIMITS } from '@/constants/project'
import { queryClient, queryKeys } from '@/lib/queryClient'
import { getErrorCode, getErrorMessage } from '@/lib/errors'
import { toast } from '@/stores/toastStore'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { Label } from '@/components/ui/label'
import { cn } from '@/lib/utils'

const SCRIPT_VIEW = { OVERVIEW: 'overview', SOURCE: 'source' } as const

interface ProjectWorkspaceProps {
  accessToken: string
  projectId: number | string
  initialStage?: string
  initialChapterId?: number | null
  onBack?: () => void
  onNavigateStage?: (stage: string, search?: string) => void | Promise<boolean> | boolean
  onNavigateChapter?: (chapterId: number, search?: string) => Promise<boolean> | boolean
}

/** 项目概览、章节概要和原文编辑共用创作工作台（Obsidian 纯黑三栏专业布局）。 */
export default function ProjectWorkspace({
  accessToken,
  projectId,
  initialStage = 'OVERVIEW',
  initialChapterId = null,
  onBack,
  onNavigateStage,
  onNavigateChapter,
}: ProjectWorkspaceProps) {
  const { t } = useTranslation()
  const confirm = useWorkspaceConfirm()
  const confirmDiscard = useDiscardChangesConfirmation()
  const initialCachedWorkspace = queryClient.getQueryData<any>(queryKeys.projects.workspace(projectId)) ?? null
  const initialStageResolved = initialChapterId ? 'SCRIPT_CHAPTER' : initialStage
  const initialEditorStage = initialStageResolved === 'SCRIPT' || initialStageResolved === 'SCRIPT_CHAPTER'
  const initialSelectedChapterId = initialEditorStage
    ? initialChapterId ?? initialCachedWorkspace?.script?.chapters?.[0]?.id ?? null
    : null
  const initialCachedChapter = initialSelectedChapterId != null
    ? queryClient.getQueryData<any>(queryKeys.projects.chapter(projectId, initialSelectedChapterId)) ?? null
    : null

  const [workspace, setWorkspace] = useState<any>(() => initialCachedWorkspace)
  const [loading, setLoading] = useState(() => !initialCachedWorkspace)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [chapter, setChapter] = useState<any>(() => initialCachedChapter)
  const [title, setTitle] = useState(() => initialCachedChapter?.title || '')
  const [text, setText] = useState(() => initialCachedChapter?.rawContent || '')
  const [conflict, setConflict] = useState(false)
  const [showGeneration, setShowGeneration] = useState(false)
  const [instruction, setInstruction] = useState('')
  const [showImport, setShowImport] = useState(false)
  const [mobileView, setMobileView] = useState<'directory' | 'content' | 'assets'>('content')
  const [scriptView, setScriptView] = useState<'overview' | 'source'>(SCRIPT_VIEW.OVERVIEW)
  const [editingSource, setEditingSource] = useState(false)
  const scope = useRef(0)
  const current = useRef<{ chapter: any; title: string; text: string }>({ chapter: null, title: '', text: '' })
  current.current = { chapter, title, text }

  const stage = initialChapterId ? 'SCRIPT_CHAPTER' : initialStage
  const editorStage = stage === 'SCRIPT' || stage === 'SCRIPT_CHAPTER'
  const chapters: any[] = workspace?.script?.chapters || []
  const selectedChapterId = editorStage && !showImport ? initialChapterId ?? chapters[0]?.id : null
  const loadedChapter = chapter && String(chapter.id) === String(selectedChapterId) ? chapter : null
  const selectedChapter = loadedChapter || chapters.find((item) => String(item.id) === String(selectedChapterId))
  const showChapterOverview = Boolean(selectedChapter && scriptView === SCRIPT_VIEW.OVERVIEW)
  const dirty = chapter
    ? title !== (chapter.title || '') || text !== (chapter.rawContent || '')
    : Boolean(title || text)

  useUnsavedChanges(dirty)

  const loadWorkspace = useCallback(async (force = false) => {
    const version = ++scope.current
    const cached = queryClient.getQueryData<any>(queryKeys.projects.workspace(projectId))
    if (!cached) setLoading(true)
    try {
      const result = await queryClient.fetchQuery({
        queryKey: queryKeys.projects.workspace(projectId),
        queryFn: () => getProjectWorkspace(accessToken, projectId),
        ...(force ? { staleTime: 0 } : {}),
      })
      if (version === scope.current) {
        setWorkspace(result)
        setError('')
      }
    } catch (failure) {
      if (version === scope.current) {
        setError(failure instanceof Error ? failure.message : String(failure))
      }
    } finally {
      if (version === scope.current) setLoading(false)
    }
  }, [accessToken, projectId])

  useEffect(() => {
    void loadWorkspace(false)
    return () => { scope.current += 1 }
  }, [loadWorkspace])

  useEffect(() => {
    let stopped = false
    setConflict(false); setEditingSource(false)
    if (!selectedChapterId) {
      setChapter(null); setTitle(''); setText('')
      return undefined
    }
    const cached = queryClient.getQueryData<any>(queryKeys.projects.chapter(projectId, selectedChapterId)) ?? null
    if (cached) {
      setChapter(cached)
      setTitle(cached.title || '')
      setText(cached.rawContent || '')
    } else {
      setChapter(null); setTitle(''); setText('')
    }
    setScriptView(SCRIPT_VIEW.OVERVIEW)
    setMobileView('content')
    queryClient
      .fetchQuery({
        queryKey: queryKeys.projects.chapter(projectId, selectedChapterId),
        queryFn: () => getProjectChapter(accessToken, projectId, selectedChapterId),
      })
      .then((result) => {
        if (!stopped) {
          setChapter(result)
          setTitle(result.title || '')
          setText(result.rawContent || '')
        }
      })
      .catch((failure: Error) => { if (!stopped) setError(failure.message) })
    return () => { stopped = true }
  }, [accessToken, projectId, selectedChapterId])

  useEffect(() => {
    const refresh = async (event: Event) => {
      const detail = (event as CustomEvent).detail
      if (String(detail?.projectId) !== String(projectId)) return
      void loadWorkspace(true)
      const before = current.current
      if (!before.chapter) return
      try {
        const latest = await queryClient.fetchQuery({
          queryKey: queryKeys.projects.chapter(projectId, before.chapter.id),
          queryFn: () => getProjectChapter(accessToken, projectId, before.chapter.id),
          staleTime: 0,
        })
        const editor = current.current
        if (editor.chapter?.id !== latest.id) return
        const edited = editor.title !== (editor.chapter.title || '') || editor.text !== (editor.chapter.rawContent || '')
        if (edited) {
          if (latest.revision !== editor.chapter.revision) setConflict(true)
          return
        }
        setChapter(latest); setTitle(latest.title || ''); setText(latest.rawContent || '')
      } catch (failure) {
        setError(failure instanceof Error ? failure.message : String(failure))
      }
    }
    window.addEventListener(CREATIVE_PROJECT_CHANGED, refresh)
    return () => window.removeEventListener(CREATIVE_PROJECT_CHANGED, refresh)
  }, [accessToken, projectId, loadWorkspace])

  useEffect(() => {
    if (!workspace?.tasks?.some((task: any) => ['QUEUED', 'RUNNING'].includes(task.status))) return undefined
    let stopped = false
    let timer: number | undefined
    const poll = async () => {
      await loadWorkspace(true)
      if (!stopped) timer = window.setTimeout(poll, 3000)
    }
    timer = window.setTimeout(poll, 3000)
    return () => { stopped = true; window.clearTimeout(timer) }
  }, [workspace?.tasks, loadWorkspace])

  const execute = async (action: () => Promise<void>) => {
    if (busy) return
    setBusy(true); setError('')
    try {
      await action()
    } catch (failure: unknown) {
      if (getErrorCode(failure) === REVISION_CONFLICT_CODE) setConflict(true)
      const message = getErrorMessage(failure)
      setError(message)
      toast.error(message)
    } finally {
      setBusy(false)
    }
  }

  const save = () => execute(async () => {
    if (!title.trim() || !text.trim()) throw new Error('请填写章节标题和正文')
    if (chapter) {
      const result = await saveProjectChapter(accessToken, projectId, chapter.id, {
        title,
        synopsis: chapter.synopsis,
        rawContent: text,
        sourceType: chapter.sourceType,
        scenes: chapter.scenes || [],
        expectedRevision: chapter.revision,
      })
      queryClient.setQueryData(queryKeys.projects.chapter(projectId, chapter.id), result)
      setChapter(result); setTitle(result.title || ''); setText(result.rawContent || '')
      setConflict(false); setEditingSource(false)
    } else {
      const imported = await importProjectChapter(accessToken, projectId, { title, rawContent: text, sourceType: 'MANUAL' })
      queryClient.setQueryData(queryKeys.projects.chapter(projectId, imported.id), imported)
      setTitle(''); setText(''); setShowImport(false)
      await loadWorkspace(true)
      await onNavigateChapter?.(imported.id)
      return
    }
    await loadWorkspace(true)
  })

  const importFull = (event: ChangeEvent<HTMLInputElement>): Promise<void> => {
    const file = event.target.files?.[0]
    event.target.value = ''
    if (!file) return Promise.resolve()
    return execute(async () => {
      await importProjectScript(accessToken, projectId, file, file.name.toLowerCase().endsWith('.md') ? 'MARKDOWN' : 'TXT')
      if (!dirty) setShowImport(false)
      toast.success('剧本导入任务已提交')
      notifyCreativeProjectChanged(projectId)
      await loadWorkspace(true)
    })
  }

  const startTask = (operationType: string) => execute(async () => {
    let target: any
    let prompt: string
    const parsing = operationType === CREATIVE_OPERATION.PARSE_SCRIPT
    if (parsing) {
      target = { resourceType: CREATIVE_RESOURCE.SCRIPT, resourceId: workspace.script.id }
      prompt = t('script.analysisInstruction')
    } else if (operationType === CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD) {
      target = { resourceType: CREATIVE_RESOURCE.CHAPTER, resourceId: chapter.id }
      prompt = `为章节《${chapter.title}》生成分镜`
    } else {
      target = { resourceType: CREATIVE_RESOURCE.PROJECT, resourceId: projectId }
      prompt = instruction.trim()
    }
    const run = await createManualRun(accessToken, {
      requestId: globalThis.crypto.randomUUID(),
      projectId,
      operationType,
      target,
      instruction: prompt,
      permissionPolicy: parsing ? CREATIVE_PERMISSION.READ_ONLY : CREATIVE_PERMISSION.PROPOSE_CHANGES,
    })
    openCreativeTask(run.runId, projectId)
    if (!parsing) setShowGeneration(false)
  })

  const project = workspace?.project
  const shotCount = workspace?.storyboardShotCount || 0

  const discardSource = async () => {
    if (dirty && !(await confirmDiscard())) return false
    setTitle(chapter?.title || '')
    setText(chapter?.rawContent || '')
    setConflict(false)
    setEditingSource(false)
    return true
  }

  const returnToOverview = async () => {
    if (editingSource && !(await discardSource())) return
    setScriptView(SCRIPT_VIEW.OVERVIEW)
    setMobileView('content')
  }

  const removeChapter = async () => {
    if (!(await confirm({
      title: t('confirm.deleteChapterTitle'),
      message: t('confirm.deleteChapterMessage', { title: chapter.title }),
      confirmLabel: t('common.delete'),
      danger: true,
    }))) return
    void execute(async () => {
      await deleteProjectChapter(accessToken, projectId, chapter.id)
      queryClient.removeQueries({ queryKey: queryKeys.projects.chapter(projectId, chapter.id) })
      setChapter(null); setTitle(''); setText('')
      await loadWorkspace(true)
      void onNavigateStage?.('SCRIPT')
    })
  }

  const openNewChapter = async () => {
    if ((initialChapterId || !editorStage) && !(await onNavigateStage?.('SCRIPT'))) return
    if (!initialChapterId && dirty && !(await confirmDiscard())) return
    setShowImport(true)
    setScriptView(SCRIPT_VIEW.SOURCE)
    setMobileView('content')
  }

  const openChapterOverview = async (item: any) => {
    if (String(item.id) === String(selectedChapterId)) {
      await returnToOverview()
      return
    }
    if (!(await onNavigateChapter?.(item.id))) return
    setShowImport(false)
    setScriptView(SCRIPT_VIEW.OVERVIEW)
    setMobileView('content')
  }

  const hideDirectoryOnMobile = mobileView !== 'directory' ? 'hidden lg:flex' : 'flex'
  const hideContentOnMobile = mobileView !== 'content' ? 'hidden lg:flex' : 'flex'

  return (
    <section className="flex w-full flex-col gap-2.5 text-[13px] lg:h-[var(--studio-viewport-height,100dvh)] lg:overflow-hidden">
      <ProjectStudioHeader
        project={project}
        projectId={projectId}
        stage={editorStage ? 'SCRIPT' : 'OVERVIEW'}
        loading={loading}
        summary={[`${chapters.length} 章`, editorStage ? selectedChapter?.title : `${shotCount} 个镜头`].filter(Boolean).join(' · ')}
        onBack={onBack}
        onNavigateStage={(value) => { if (value !== stage) void onNavigateStage?.(value) }}
      >
        {editorStage ? (
          <>
            <Button
              variant="secondary"
              size="sm"
              disabled={busy || !workspace?.script?.id}
              onClick={() => { void startTask(CREATIVE_OPERATION.PARSE_SCRIPT) }}
            >
              <WandSparkles size={14} />
              <span>解析剧本</span>
            </Button>
            {selectedChapter ? (
              <Button
                size="sm"
                disabled={busy || dirty || !chapter}
                title={dirty ? '请先保存章节，再生成分镜' : ''}
                onClick={() => { void startTask(CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD) }}
              >
                <Film size={14} />
                <span>生成分镜</span>
              </Button>
            ) : (
              <Button
                size="sm"
                disabled={busy || !project}
                onClick={() => {
                  setShowGeneration((value) => (scriptView === SCRIPT_VIEW.SOURCE ? !value : true))
                  setScriptView(SCRIPT_VIEW.SOURCE)
                  setMobileView('content')
                }}
              >
                <WandSparkles size={14} />
                <span>AI 创作章节</span>
              </Button>
            )}
          </>
        ) : (
          <>
            <Button variant="secondary" size="sm" onClick={() => { void onNavigateStage?.('STORYBOARD') }}>
              <Film size={14} />
              <span>进入分镜</span>
            </Button>
            <Button size="sm" onClick={() => { void onNavigateStage?.('SCRIPT') }}>
              <BookOpen size={14} />
              <span>进入剧本</span>
            </Button>
          </>
        )}
      </ProjectStudioHeader>

      {error && (
        <div role="alert" className="rounded-xl border border-red-500/30 bg-red-500/10 px-4 py-2.5 text-xs text-red-300">
          {error}
        </div>
      )}

      {!editorStage ? (
        <ProjectOverview
          accessToken={accessToken}
          projectId={projectId}
          busy={busy}
          onNavigateStage={onNavigateStage}
          onNavigateChapter={onNavigateChapter}
          onImportScript={importFull}
          onOpenNewChapter={() => { void openNewChapter() }}
          onProjectUpdated={() => loadWorkspace(true)}
        />
      ) : (
        <>
          {/* 移动端三栏切换胶囊 */}
          <div
            role="group"
            aria-label="剧本工作区"
            className="flex gap-1 rounded-xl border border-white/[0.08] bg-[#111113] p-1 lg:hidden"
          >
            {([
              ['directory', '章节目录'],
              ['content', showChapterOverview ? '章节概览' : '原文'],
              ...(selectedChapter ? [['assets', '章节资产'] as const] : []),
            ] as const).map(([value, label]) => (
              <button
                key={value}
                type="button"
                aria-pressed={mobileView === value}
                onClick={() => setMobileView(value)}
                className={cn(
                  'h-8 flex-1 cursor-pointer rounded-lg text-xs font-medium transition-colors',
                  mobileView === value ? 'bg-white text-zinc-950' : 'text-zinc-400 hover:text-zinc-100',
                )}
              >
                {label}
              </button>
            ))}
          </div>

          {/* 主体三栏（有章节时）或两栏网格：左窄目录 / 中章节详情 / 右宽资产 */}
          <div
            data-view={mobileView}
            className={cn(
              'grid flex-1 grid-cols-1 items-stretch gap-3 lg:min-h-0 lg:overflow-hidden',
              selectedChapter
                ? 'lg:grid-cols-[176px_minmax(0,1.25fr)_minmax(340px,1fr)] xl:grid-cols-[188px_minmax(0,1.3fr)_minmax(380px,1.05fr)]'
                : 'lg:grid-cols-[184px_minmax(0,1fr)]',
            )}
          >
            <aside
              aria-label="章节目录"
              className={cn(
                hideDirectoryOnMobile,
                'min-w-0 flex-col gap-2 rounded-2xl border border-white/[0.08] bg-[#111113] p-2.5 lg:h-full lg:min-h-0 lg:overflow-hidden',
              )}
            >
              <header className="flex shrink-0 items-center justify-between border-b border-white/[0.07] px-1 pb-2">
                <strong className="text-xs font-semibold text-zinc-100">章节目录</strong>
                <span className="rounded-md bg-white/[0.06] px-1.5 py-0.5 text-[11px] tabular-nums text-zinc-400">
                  {chapters.length} 章
                </span>
              </header>

              <div className="min-h-0 flex-1 space-y-1 overflow-y-auto overscroll-contain pr-0.5">
                {workspace && !chapters.length && (
                  <p className="py-6 text-center text-xs text-zinc-500">暂无章节</p>
                )}
                {chapters.map((item) => {
                  const active = String(item.id) === String(selectedChapterId)
                  return (
                    <button
                      key={item.id}
                      type="button"
                      aria-current={active || undefined}
                      onClick={() => { void openChapterOverview(item) }}
                      className={cn(
                        'flex w-full cursor-pointer flex-col gap-0.5 rounded-lg border px-2 py-1.5 text-left transition-all duration-150',
                        active
                          ? 'border-white/[0.18] bg-white/[0.09] text-white'
                          : 'border-transparent bg-transparent text-zinc-300 hover:bg-white/[0.04] hover:text-white',
                      )}
                    >
                      <span className="flex items-center gap-1.5">
                        <BookOpen size={12} aria-hidden="true" className="shrink-0 text-zinc-400" />
                        <strong title={item.title} className="truncate text-xs font-medium">
                          {item.title}
                        </strong>
                      </span>
                      <small className="pl-[18px] text-[10px] text-zinc-500">
                        {item.sceneCount || 0} 场景 · {item.rawContentLength || 0} 字
                      </small>
                    </button>
                  )
                })}
              </div>

              <Button
                variant="secondary"
                size="sm"
                disabled={!project || busy}
                onClick={() => { void openNewChapter() }}
                className="w-full shrink-0"
              >
                <Plus size={14} />
                <span>新增章节</span>
              </Button>
            </aside>

            {selectedChapter ? (
              <ScriptChapterWorkspace
                key={`${projectId}:${selectedChapterId}`}
                chapter={selectedChapter}
                project={project}
                projectId={projectId}
                accessToken={accessToken}
                mobileView={mobileView}
                onShowAssets={() => setMobileView('assets')}
                onOpenSource={() => { setScriptView(SCRIPT_VIEW.SOURCE); setMobileView('content') }}
                sourcePanel={
                  scriptView === SCRIPT_VIEW.SOURCE ? (
                    <ScriptChapterSource
                      chapter={selectedChapter}
                      ready={Boolean(loadedChapter)}
                      title={title}
                      text={text}
                      editing={editingSource}
                      busy={busy}
                      dirty={dirty}
                      onOverview={() => { void returnToOverview() }}
                      onImport={importFull}
                      onToggleEditing={() => { if (editingSource) void discardSource(); else setEditingSource(true) }}
                      onDelete={() => { void removeChapter() }}
                      onSave={() => { void save() }}
                      onTitleChange={setTitle}
                      onTextChange={setText}
                    >
                      {conflict && (
                        <div
                          role="alert"
                          className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-amber-500/35 bg-amber-500/10 px-3.5 py-2.5 text-xs text-amber-200"
                        >
                          <span>章节已发生变化，当前编辑仍保留。</span>
                          <Button
                            variant="secondary"
                            size="sm"
                            onClick={async () => {
                              if (!(await confirmDiscard(t('confirm.reloadChapter')))) return
                              void execute(async () => {
                                const latest = await queryClient.fetchQuery({
                                  queryKey: queryKeys.projects.chapter(projectId, chapter.id),
                                  queryFn: () => getProjectChapter(accessToken, projectId, chapter.id),
                                  staleTime: 0,
                                })
                                setChapter(latest); setTitle(latest.title || ''); setText(latest.rawContent || ''); setConflict(false)
                              })
                            }}
                          >
                            重新加载最新章节
                          </Button>
                        </div>
                      )}
                    </ScriptChapterSource>
                  ) : undefined
                }
              />
            ) : (
              <section
                aria-label="剧本创作"
                className={cn(
                  hideContentOnMobile,
                  'min-w-0 flex-col gap-4 rounded-2xl border border-white/[0.08] bg-[#111113] p-5 lg:h-full lg:min-h-0 lg:overflow-y-auto lg:overscroll-contain',
                )}
              >
                <header className="flex items-center justify-between gap-3 border-b border-white/[0.08] pb-3.5">
                  <h2 className="text-base font-semibold text-zinc-50">剧本创作</h2>
                  <label className="inline-flex h-8 cursor-pointer items-center gap-1.5 rounded-lg border border-white/[0.1] bg-[#1c1c20] px-3 text-xs font-medium text-zinc-100 transition-colors hover:border-white/[0.18] hover:bg-[#25252b]">
                    <FileText size={13} />
                    <span>导入剧本</span>
                    <input
                      type="file"
                      disabled={busy || !project}
                      accept=".txt,.md,text/plain,text/markdown"
                      onChange={importFull}
                      className="sr-only"
                    />
                  </label>
                </header>

                {showGeneration && (
                  <section className="space-y-3 rounded-xl border border-white/[0.09] bg-[#16161a] p-4">
                    <h3 className="text-xs font-semibold text-zinc-100">AI 创作新章节</h3>
                    <Textarea
                      rows={4}
                      maxLength={12000}
                      value={instruction}
                      onChange={(event) => setInstruction(event.target.value)}
                      placeholder="描述本章剧情目标、角色和风格，生成后可先预览再批准。"
                    />
                    <div className="flex flex-wrap items-center gap-2">
                      <Button
                        size="sm"
                        disabled={busy || !instruction.trim()}
                        onClick={() => { void startTask(CREATIVE_OPERATION.GENERATE_SCRIPT_CHAPTER) }}
                      >
                        生成章节提案
                      </Button>
                      <Button variant="secondary" size="sm" onClick={() => setShowGeneration(false)}>
                        收起
                      </Button>
                    </div>
                  </section>
                )}

                {showImport ? (
                  <div className="space-y-4">
                    <div className="space-y-1.5">
                      <Label>章节标题</Label>
                      <Input
                        maxLength={PROJECT_LIMITS.chapterTitle}
                        value={title}
                        onChange={(event) => setTitle(event.target.value)}
                      />
                    </div>
                    <div className="space-y-1.5">
                      <Label>正文</Label>
                      <Textarea
                        rows={12}
                        value={text}
                        onChange={(event) => setText(event.target.value)}
                        placeholder="在这里写下故事…"
                      />
                    </div>
                    <div className="flex items-center justify-between">
                      <small className="text-xs tabular-nums text-zinc-500">{text.length} 字</small>
                      <Button
                        disabled={busy || !title.trim() || !text.trim()}
                        onClick={() => { void save() }}
                      >
                        <Save size={14} />
                        <span>保存新章节</span>
                      </Button>
                    </div>
                  </div>
                ) : (
                  <div className="flex flex-col items-center justify-center gap-3 py-16 text-center">
                    {loading || (selectedChapterId && !error) ? (
                      <div className="flex items-center gap-2 text-xs text-zinc-400">
                        <LoaderCircle size={16} className="animate-spin" />
                        <span>正在加载剧本…</span>
                      </div>
                    ) : project ? (
                      <>
                        <BookOpen size={32} className="text-zinc-500" />
                        <h2 className="text-base font-semibold text-zinc-100">
                          {chapters.length ? '选择一个章节，继续创作' : '你的故事，从这里开始'}
                        </h2>
                        <p className="text-xs text-zinc-400">导入 TXT / Markdown 剧本，或手动写下第一章。</p>
                        <Button variant="secondary" size="sm" disabled={busy} onClick={() => { void openNewChapter() }}>
                          <Plus size={14} />
                          <span>手动新增章节</span>
                        </Button>
                      </>
                    ) : null}
                  </div>
                )}
              </section>
            )}
          </div>
        </>
      )}
    </section>
  )
}
