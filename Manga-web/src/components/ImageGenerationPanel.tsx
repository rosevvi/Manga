import { useEffect, useRef, useState, type FormEvent } from 'react'
import { createManualRun } from '@/api/creativeRunApi'
import { listImageGenerationOptions, listVideoGenerationOptions } from '@/api/generationApi'
import { PROMPT_DRAFT_FIELD } from '@/api/promptDraftApi'
import { CREATIVE_OPERATION, CREATIVE_PERMISSION, CREATIVE_RESOURCE } from '@/constants/creative'
import { DEFAULT_VIDEO_SETTINGS, IMAGE_PROMPT_MAX_LENGTH, IMAGE_SIZES, VIDEO_SECONDS_RANGE } from '@/constants/generation'
import PromptDraftControl from './PromptDraftControl'
import VideoMediaReferencesField from './VideoMediaReferencesField'
import WorkspaceSelect from './WorkspaceSelect'
import { openCreativeTask } from './creativeTaskEvents'
import { shotImageRunRequest } from './changeSetPreview'
import {
  buildVideoMediaPayload,
  EMPTY_VIDEO_MEDIA_SELECTION,
  validateVideoMediaSelection,
  type VideoMediaSelection,
} from './videoMediaReferences'
import type { VideoDurationRecommendation } from './videoPromptHelpers'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { Label } from '@/components/ui/label'

interface VideoSettings {
  seconds: number
  aspectRatio: string
}

interface ImageGenerationPanelProps {
  accessToken: string
  projectId: number | string
  chapterId?: number | string | null
  shots?: any[]
  selectedShot?: any
  mediaType?: 'IMAGE' | 'VIDEO'
  promptOverride?: string
  unsavedShot?: boolean
  videoSettings?: VideoSettings
  onVideoSettingsChange?: (patch: Partial<VideoSettings>) => void
  /** 可选受控的视频生成模式与参考素材状态（用于与左侧视频提示词 @ 引用实时联动）。 */
  videoMedia?: VideoMediaSelection
  onVideoMediaChange?: (next: VideoMediaSelection) => void
  /** 可选推荐时长建议（按对白字数与动作密度估算）。 */
  recommendedDuration?: VideoDurationRecommendation | null
  /** 选中视频模型变化回调，便于上层同步参考图上限校验。 */
  onSelectedModelChange?: (model: string | null) => void
}

/** 镜头生成表单按媒体类型加载用户配置，直接提交用户选定的参数。 */
export default function ImageGenerationPanel({
  accessToken,
  projectId,
  chapterId,
  shots = [],
  selectedShot,
  mediaType = 'IMAGE',
  promptOverride,
  unsavedShot = false,
  videoSettings = DEFAULT_VIDEO_SETTINGS,
  onVideoSettingsChange,
  videoMedia: controlledVideoMedia,
  onVideoMediaChange,
  recommendedDuration,
  onSelectedModelChange,
}: ImageGenerationPanelProps) {
  const video = mediaType === 'VIDEO'
  const { seconds, aspectRatio } = videoSettings
  const [options, setOptions] = useState<any[]>([])
  const [optionKey, setOptionKey] = useState('')
  const [shotId, setShotId] = useState('')
  const [size, setSize] = useState<string>(IMAGE_SIZES[0])
  const [localPrompt, setLocalPrompt] = useState('')
  const [localVideoMedia, setLocalVideoMedia] = useState<VideoMediaSelection>(EMPTY_VIDEO_MEDIA_SELECTION)
  const [runId, setRunId] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const scope = useRef(0)

  const videoMedia = controlledVideoMedia ?? localVideoMedia
  const setVideoMedia = onVideoMediaChange ?? setLocalVideoMedia

  useEffect(() => {
    const expected = ++scope.current
    setOptions([]); setOptionKey(''); setError('')
    const listOptions = video ? listVideoGenerationOptions : listImageGenerationOptions
    listOptions(accessToken)
      .then((items: any[]) => {
        if (scope.current !== expected) return
        const preferred = items.findIndex((item) => item.configId != null)
        setOptions(items)
        setOptionKey(items.length ? String(Math.max(0, preferred)) : '')
      })
      .catch((failure: Error) => { if (scope.current === expected) setError(failure.message) })
    return () => { scope.current += 1 }
  }, [accessToken, projectId, video])

  useEffect(() => {
    setShotId(selectedShot ? String(selectedShot.id) : '')
    setLocalPrompt(selectedShot?.content || selectedShot?.title || '')
    if (!controlledVideoMedia) {
      setLocalVideoMedia(EMPTY_VIDEO_MEDIA_SELECTION)
    }
  }, [selectedShot?.id, controlledVideoMedia])

  const prompt = promptOverride ?? localPrompt
  const selected = options[Number(optionKey)]
  const selectedModel = selected?.model ?? null

  useEffect(() => {
    if (video) {
      onSelectedModelChange?.(selectedModel)
    }
  }, [video, selectedModel, onSelectedModelChange])
  const imageSizes: string[] = selected?.sizes?.length ? selected.sizes : [...IMAGE_SIZES]
  const selectedSize = imageSizes.includes(size) ? size : imageSizes[0]
  const videoMediaValidation = video ? validateVideoMediaSelection(videoMedia, selected?.model) : null

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    if (unsavedShot || busy || !selected || !shotId || !prompt.trim() || videoMediaValidation) return
    const expected = scope.current
    setBusy(true); setError('')
    try {
      const [width, height] = selectedSize.split('x').map(Number)
      const imageParameters = {
        shotId: Number(shotId),
        provider: selected.provider,
        configId: selected.configId,
        model: selected.model,
        prompt: prompt.trim(),
        width,
        height,
      }
      const videoParameters = {
        shotId: Number(shotId),
        configId: selected.configId,
        prompt: prompt.trim(),
        seconds,
        aspectRatio,
        ...buildVideoMediaPayload(videoMedia),
      }
      const requestId = globalThis.crypto.randomUUID()
      const request = video ? {
        requestId,
        projectId,
        operationType: CREATIVE_OPERATION.GENERATE_SHOT_VIDEO,
        permissionPolicy: CREATIVE_PERMISSION.PROPOSE_CHANGES,
        target: { resourceType: CREATIVE_RESOURCE.STORYBOARD_SHOT, resourceId: Number(shotId) },
        instruction: JSON.stringify(videoParameters),
      } : shotImageRunRequest(projectId, requestId, imageParameters)
      const run = await createManualRun(accessToken, request)
      if (scope.current === expected) {
        setRunId(run.runId)
        openCreativeTask(run.runId, projectId)
      }
    } catch (failure) {
      if (scope.current === expected) setError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      if (scope.current === expected) setBusy(false)
    }
  }

  return (
    <section className="image-generation-panel space-y-3 rounded-xl border border-white/[0.08] bg-[#141418] p-3.5 text-xs">
      <h3 className="text-xs font-semibold text-zinc-200">{video ? '视频生成' : '图片生成'}</h3>
      <form className="space-y-3" onSubmit={submit}>
        {!selectedShot && (
          <div className="space-y-1.5">
            <Label>镜头</Label>
            <WorkspaceSelect
              label="目标镜头"
              value={shotId}
              onChange={(id) => {
                const nextId = String(id)
                setShotId(nextId)
                const shot = shots.find((item) => String(item.id) === nextId)
                setLocalPrompt(shot?.content || shot?.title || '')
              }}
              options={shots.map((shot) => ({ value: String(shot.id), label: `${shot.shotNumber} · ${shot.title}` }))}
            />
          </div>
        )}

        <div className="space-y-1.5">
          <Label>模型</Label>
          <WorkspaceSelect
            label="模型"
            value={optionKey}
            onChange={(val) => setOptionKey(String(val))}
            options={options.map((option, index) => ({
              value: String(index),
              label: `${option.name} · ${option.model}`,
            }))}
          />
        </div>

        {video ? (
          <div className="space-y-3">
            <div className="grid grid-cols-2 gap-2.5">
              <div className="space-y-1.5">
                <Label>画幅</Label>
                <WorkspaceSelect
                  label="画幅"
                  value={aspectRatio}
                  onChange={(value) => onVideoSettingsChange?.({ aspectRatio: String(value) })}
                  options={['16:9', '9:16', '1:1', '4:3', '3:4', '21:9'].map((ratio) => ({ value: ratio, label: ratio }))}
                />
              </div>
              <div className="space-y-1.5">
                <Label>时长</Label>
                <div className="flex items-center gap-1.5">
                  <Input
                    type="number"
                    aria-label="时长（秒）"
                    required
                    min={VIDEO_SECONDS_RANGE.min}
                    max={VIDEO_SECONDS_RANGE.max}
                    value={seconds}
                    onChange={(event) => onVideoSettingsChange?.({ seconds: Number(event.target.value) })}
                  />
                  <span className="shrink-0 text-zinc-400">秒</span>
                </div>
              </div>
            </div>

            {recommendedDuration && (
              <div
                className={
                  recommendedDuration.exceedsMax
                    ? 'flex flex-wrap items-center justify-between gap-1.5 rounded-lg border border-amber-500/30 bg-amber-500/10 px-2.5 py-1.5 text-[10px] text-amber-200'
                    : 'flex flex-wrap items-center justify-between gap-1.5 rounded-lg border border-white/[0.07] bg-[#101014] px-2.5 py-1.5 text-[10px] text-zinc-400'
                }
              >
                <span>
                  建议时长 <strong className="text-zinc-100">{recommendedDuration.seconds} 秒</strong>（{recommendedDuration.reason}）
                </span>
                {seconds !== recommendedDuration.seconds && onVideoSettingsChange && (
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => onVideoSettingsChange({ seconds: recommendedDuration.seconds })}
                    className="cursor-pointer rounded border border-white/[0.16] bg-white/[0.08] px-1.5 py-0.5 text-[10px] font-medium text-white transition-colors hover:bg-white/[0.16] disabled:opacity-40"
                  >
                    应用 {recommendedDuration.seconds}s
                  </button>
                )}
              </div>
            )}

            <VideoMediaReferencesField
              accessToken={accessToken}
              projectId={projectId}
              chapterId={chapterId ?? selectedShot?.chapterId ?? null}
              selectedShot={selectedShot}
              model={selected?.model}
              value={videoMedia}
              disabled={busy}
              onChange={setVideoMedia}
            />
          </div>
        ) : (
          <div className="space-y-1.5">
            <Label>尺寸</Label>
            <WorkspaceSelect
              label="尺寸"
              value={selectedSize}
              onChange={(val) => setSize(String(val))}
              options={imageSizes.map((value) => ({ value, label: value }))}
            />
          </div>
        )}

        {promptOverride === undefined && (
          <PromptDraftControl
            key={`shot-image-prompt:${shotId}:${video}`}
            accessToken={accessToken}
            projectId={projectId}
            request={
              !video && shotId
                ? { field: PROMPT_DRAFT_FIELD.SHOT_IMAGE_PROMPT, shotId: Number(shotId) }
                : null
            }
            label="提示词"
            value={localPrompt}
            disabled={busy}
            bilingual={!video}
            field={video ? PROMPT_DRAFT_FIELD.VIDEO_PROMPT : PROMPT_DRAFT_FIELD.SHOT_IMAGE_PROMPT}
            onApply={(candidate) => setLocalPrompt(candidate)}
          >
            {(trigger, feedback, binding, instructionBar) => (
              <div className="space-y-1.5">
                <div className="flex items-center gap-2">
                  <Label>提示词</Label>
                  {trigger}
                  <small className="ml-auto text-[11px] tabular-nums text-zinc-500">
                    {binding.value.length} / {IMAGE_PROMPT_MAX_LENGTH}
                  </small>
                </div>
                {instructionBar}
                <Textarea
                  required
                  rows={4}
                  maxLength={IMAGE_PROMPT_MAX_LENGTH}
                  disabled={busy || binding.translating}
                  value={binding.value}
                  onChange={(event) => binding.onChange(event.target.value)}
                />
                {feedback}
              </div>
            )}
          </PromptDraftControl>
        )}

        <div className="space-y-1 text-[11px] text-zinc-500">
          <p>
            {selected
              ? (video ? '生成单个 720P MP4。' : '生成单张 PNG。')
              : '请在 AI 配置页启用对应类型的模型。'}
          </p>
          {unsavedShot && <p className="text-amber-300">保存镜头修改后可生成视频。</p>}
          {!unsavedShot && promptOverride === '' && <p className="text-amber-300">请先在镜头详情中填写并保存视频提示词。</p>}
          {!unsavedShot && videoMediaValidation && <p className="text-amber-300">{videoMediaValidation}</p>}
        </div>

        <Button
          type="submit"
          size="sm"
          className="w-full"
          disabled={unsavedShot || busy || !shotId || !prompt.trim() || !selected || Boolean(videoMediaValidation)}
        >
          {busy ? '提交生成中…' : video ? '生成视频' : '生成图片'}
        </Button>
      </form>

      {error && <p role="alert" className="text-xs text-red-300">{error}</p>}
      {runId && (
        <Button variant="secondary" size="sm" className="w-full" onClick={() => openCreativeTask(runId, projectId)}>
          查看生成任务
        </Button>
      )}
    </section>
  )
}
