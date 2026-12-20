import { useEffect, useRef, useState, type FormEvent } from 'react'
import { createManualRun } from '@/api/creativeRunApi'
import { listImageGenerationOptions, listVideoGenerationOptions } from '@/api/generationApi'
import { PROMPT_DRAFT_FIELD, PROMPT_LANGUAGE, type PromptLanguage } from '@/api/promptDraftApi'
import { CREATIVE_OPERATION, CREATIVE_PERMISSION, CREATIVE_RESOURCE } from '@/constants/creative'
import { DEFAULT_VIDEO_SETTINGS, IMAGE_PROMPT_MAX_LENGTH, IMAGE_SIZES, VIDEO_MEDIA_LIMITS, VIDEO_SECONDS_RANGE } from '@/constants/generation'
import PromptDraftControl, { type BilingualDisplayState } from './PromptDraftControl'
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
import { EXPANSION_LABELS, usesAdaptiveKeyframes, videoOutput, type VideoOutputDraft, type VideoOutputOptions } from './videoOutput'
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
  /** 当前界面选中的提示词语言（切到中文即发送中文，切到英文即发送英文）。 */
  promptLanguage?: PromptLanguage
  /** 是否正在翻译所选语言的提示词。 */
  promptTranslating?: boolean
  unsavedShot?: boolean
  videoSettings?: VideoSettings
  onVideoSettingsChange?: (patch: Partial<VideoSettings>) => void
  /** 可选受控的视频生成模式与参考素材状态（用于与左侧视频提示词 @ 引用实时联动）。 */
  videoMedia?: VideoMediaSelection
  onVideoMediaChange?: (next: VideoMediaSelection) => void
  /** 可选推荐时长建议（按对白字数与动作密度估算）。 */
  recommendedDuration?: VideoDurationRecommendation | null
  /** 选中视频模型变化回调，便于上层同步参考图上限校验。 */
  onReferenceLimitChange?: (maxImages: number) => void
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
  promptLanguage,
  promptTranslating = false,
  unsavedShot = false,
  videoSettings = DEFAULT_VIDEO_SETTINGS,
  onVideoSettingsChange,
  videoMedia: controlledVideoMedia,
  onVideoMediaChange,
  recommendedDuration,
  onReferenceLimitChange,
}: ImageGenerationPanelProps) {
  const video = mediaType === 'VIDEO'
  const { seconds, aspectRatio } = videoSettings
  const [options, setOptions] = useState<any[]>([])
  const [outputDraft, setOutputDraft] = useState<VideoOutputDraft>({})
  const [optionKey, setOptionKey] = useState('')
  const [shotId, setShotId] = useState('')
  const [size, setSize] = useState<string>(IMAGE_SIZES[0])
  const [localPrompt, setLocalPrompt] = useState('')
  const [localPromptZh, setLocalPromptZh] = useState('')
  const [localPromptState, setLocalPromptState] = useState<BilingualDisplayState>({
    lang: PROMPT_LANGUAGE.EN,
    value: '',
    translating: false,
  })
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
    setLocalPromptZh('')
    setLocalPromptState({ lang: PROMPT_LANGUAGE.EN, value: '', translating: false })
    if (!controlledVideoMedia) {
      setLocalVideoMedia(EMPTY_VIDEO_MEDIA_SELECTION)
    }
  }, [selectedShot?.id, controlledVideoMedia])

  const activeLanguage: PromptLanguage = promptOverride !== undefined
    ? (promptLanguage ?? PROMPT_LANGUAGE.EN)
    : localPromptState.lang
  const effectiveTranslating = promptOverride !== undefined
    ? promptTranslating
    : localPromptState.translating
  const prompt = promptOverride !== undefined
    ? promptOverride
    : (activeLanguage === PROMPT_LANGUAGE.ZH ? (localPromptZh || localPromptState.value) : localPrompt)
  const selected = options[Number(optionKey)]
  const maxImages = selected?.videoOutput?.maxReferenceImages ?? VIDEO_MEDIA_LIMITS.standardMaxImages

  useEffect(() => {
    if (video) {
      onReferenceLimitChange?.(maxImages)
    }
  }, [video, maxImages, onReferenceLimitChange])
  const imageSizes: string[] = selected?.sizes?.length ? selected.sizes : [...IMAGE_SIZES]
  const selectedSize = imageSizes.includes(size) ? size : imageSizes[0]
  const adaptiveRatio = video && usesAdaptiveKeyframes(selected?.provider) && videoMedia.mode === 'KEYFRAME'
  const outputOptions: VideoOutputOptions | undefined = selected?.videoOutput
  const output = videoOutput(outputOptions, outputDraft, aspectRatio)
  const minSeconds = outputOptions?.minSeconds ?? VIDEO_SECONDS_RANGE.min
  const maxSeconds = outputOptions?.maxSeconds ?? VIDEO_SECONDS_RANGE.max
  const videoMediaValidation = video && (!Number.isInteger(seconds) || seconds < minSeconds || seconds > maxSeconds)
    ? '当前视频模型支持 ' + minSeconds + '–' + maxSeconds + ' 秒的整数时长'
    : video ? validateVideoMediaSelection(videoMedia, maxImages) : null

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    if (unsavedShot || busy || effectiveTranslating || !selected || !shotId || !prompt.trim() || videoMediaValidation) return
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
        output,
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
      <div className="flex items-center justify-between gap-2">
        <h3 className="text-xs font-semibold text-zinc-200">{video ? '视频生成' : '图片生成'}</h3>
        <span
          className={
            activeLanguage === PROMPT_LANGUAGE.ZH
              ? 'rounded-md border border-emerald-500/30 bg-emerald-500/10 px-1.5 py-0.5 text-[10px] font-medium text-emerald-300'
              : 'rounded-md border border-white/[0.1] bg-white/[0.04] px-1.5 py-0.5 text-[10px] text-zinc-400'
          }
        >
          {activeLanguage === PROMPT_LANGUAGE.ZH ? '发送语言：中文' : '发送语言：英文'}
        </span>
      </div>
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
            onChange={(val) => { setOptionKey(String(val)); setOutputDraft({}) }}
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
                {adaptiveRatio ? <p className="text-xs text-zinc-400">跟随首尾帧图片</p> : <WorkspaceSelect
                  label="画幅"
                  value={aspectRatio}
                  onChange={(value) => {
                    if (value !== '1:1' && outputDraft.resolution === '1K') {
                      setOutputDraft({ ...outputDraft, resolution: undefined })
                    }
                    onVideoSettingsChange?.({ aspectRatio: String(value) })
                  }}
                  options={['16:9', '9:16', '1:1', '4:3', '3:4', '21:9'].map((ratio) => ({ value: ratio, label: ratio }))}
                />}
              </div>
              <div className="space-y-1.5">
                <Label>时长（{minSeconds}–{maxSeconds} 秒）</Label>
                <div className="flex items-center gap-1.5">
                  <Input
                    type="number"
                    aria-label="时长（秒）"
                    required
                    min={minSeconds}
                    max={maxSeconds}
                    value={seconds}
                    onChange={(event) => onVideoSettingsChange?.({ seconds: Number(event.target.value) })}
                  />
                  <span className="shrink-0 text-zinc-400">秒</span>
                </div>
              </div>
            </div>

            {selected?.provider === 'VECTRON_MINIMAX' && videoMedia.mode !== 'TEXT' && (
              <p className="text-xs text-zinc-400">请使用站内 PNG、JPEG 图片或 MP3、WAV 音频。生成时会将所选素材上传至 Vectron 网关。</p>
            )}
            {selected?.provider === 'APIMART' && videoMedia.mode !== 'TEXT' && (
              <p className="text-xs text-zinc-400">支持站内素材或公网链接。本地 JPG/PNG/WebP/GIF 图片与 MP3/WAV/M4A 音频将在提交前自动上传至 APIMart 文件服务。</p>
            )}
            {outputOptions && output && (
              <div className="grid grid-cols-2 gap-2.5">
                <div className="space-y-1.5">
                  <Label>分辨率</Label>
                  <WorkspaceSelect
                    label="分辨率"
                    value={output.resolution}
                    disabled={busy || outputOptions.resolutions.length === 1}
                    options={outputOptions.resolutions
                      .filter((value) => value !== '1K' || aspectRatio === '1:1')
                      .map((value) => ({ value, label: value === '1K' ? '1K · 1024×1024' : value }))}
                    onChange={(value) => setOutputDraft({ ...outputDraft, resolution: String(value) })}
                  />
                </div>
                {outputOptions.supportsSeed && (
                  <div className="space-y-1.5">
                    <Label>随机种子</Label>
                    <Input
                      type="number" aria-label="随机种子" min={0} max={2147483647} step={1}
                      placeholder="留空随机" disabled={busy} value={outputDraft.seed ?? ''}
                      onChange={(event) => setOutputDraft({ ...outputDraft, seed: event.target.value })}
                    />
                  </div>
                )}
                {outputOptions.supportsAudio && (
                  <div className="space-y-1.5">
                    <Label>生成声音</Label>
                    <WorkspaceSelect
                      label="生成声音" value={output.generateAudio ? 'on' : 'off'} disabled={busy}
                      options={[{ value: 'on', label: '有声视频' }, { value: 'off', label: '无声视频' }]}
                      onChange={(value) => setOutputDraft({ ...outputDraft, generateAudio: value === 'on' })}
                    />
                  </div>
                )}
                {output.promptExpansionMode && (
                  <div className="col-span-2 space-y-1.5">
                    <Label>提示词扩写</Label>
                    <WorkspaceSelect
                      label="提示词扩写" value={output.promptExpansionMode} disabled={busy}
                      options={outputOptions.promptExpansionModes.map((value) => ({ value, label: EXPANSION_LABELS[value] }))}
                      onChange={(value) => setOutputDraft({ ...outputDraft, promptExpansionMode: String(value) })}
                    />
                  </div>
                )}
                {outputOptions.resolutions.includes('1K') && aspectRatio !== '1:1' && (
                  <p className="col-span-2 text-[11px] text-zinc-400">切换到 1:1 画幅可选 1K 方形视频。</p>
                )}
              </div>
            )}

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
              maxImages={maxImages}
              vectron={selected?.provider === 'VECTRON_MINIMAX'}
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
            zhValue={localPromptZh}
            disabled={busy}
            bilingual={!video}
            field={video ? PROMPT_DRAFT_FIELD.VIDEO_PROMPT : PROMPT_DRAFT_FIELD.SHOT_IMAGE_PROMPT}
            onApply={(candidate) => setLocalPrompt(candidate)}
            onApplyChinese={(candidateZh) => setLocalPromptZh(candidateZh)}
            onApplyBilingual={(en, zh) => { setLocalPrompt(en); setLocalPromptZh(zh) }}
            onDisplayStateChange={setLocalPromptState}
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
              ? (video ? '生成单个 ' + (output?.resolution ?? '720P') + ' MP4。' : '生成单张 PNG。')
              : '请在 AI 配置页启用对应类型的模型。'}
          </p>
          {unsavedShot && <p className="text-amber-300">保存镜头修改后可生成视频。</p>}
          {!unsavedShot && effectiveTranslating && <p className="text-zinc-300">正在准备当前语言的提示词…</p>}
          {!unsavedShot && !effectiveTranslating && promptOverride !== undefined && !prompt.trim() && (
            <p className="text-amber-300">
              {activeLanguage === PROMPT_LANGUAGE.ZH
                ? '当前暂无中文视频提示词，请先填写并保存中文内容，或切回英文。'
                : '请先在镜头详情中填写并保存视频提示词。'}
            </p>
          )}
          {!unsavedShot && videoMediaValidation && <p className="text-amber-300">{videoMediaValidation}</p>}
        </div>

        <Button
          type="submit"
          size="sm"
          className="w-full"
          disabled={unsavedShot || busy || effectiveTranslating || !shotId || !prompt.trim() || !selected || Boolean(videoMediaValidation)}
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
