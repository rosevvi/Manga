import { useEffect, useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { Check, ChevronDown, ImagePlus, LoaderCircle, Palette, RotateCcw, Sparkles } from 'lucide-react'
import { useTranslation } from 'react-i18next'
import { getAiProviderConfigs } from '@/api/aiProviderApi'
import { analyzeArtStyle, getArtStylePresets } from '@/api/projectApi'
import { CUSTOM_ART_STYLE, PROJECT_LIMITS } from '@/constants/project'
import { queryKeys } from '@/lib/queryClient'
import ImageInput from './ImageInput'
import MediaImage from './MediaImage'
import WorkspaceSelect from './WorkspaceSelect'
import { Button } from './ui/button'
import { Label } from './ui/label'
import { Textarea } from './ui/textarea'

export interface ProjectArtStyle {
  artStyle: string
  artStyleDescription: string
  artStyleImagePrompt?: string
  artStyleImageUrl: string
}

interface ProjectArtStyleFieldsProps {
  accessToken: string
  projectId?: number
  value: ProjectArtStyle
  previewUrl?: string
  onChange: (patch: Partial<ProjectArtStyle>) => void
  onBusyChange: (busy: boolean) => void
}

export default function ProjectArtStyleFields({
  accessToken, projectId, value, previewUrl, onChange, onBusyChange,
}: ProjectArtStyleFieldsProps) {
  const { t } = useTranslation()
  const { artStyle, artStyleDescription, artStyleImagePrompt, artStyleImageUrl } = value
  const [uploading, setUploading] = useState(false)
  const [modelId, setModelId] = useState<number>()
  const [previous, setPrevious] = useState<ProjectArtStyle>()
  const presets = useQuery({
    queryKey: ['art-style-presets', accessToken, projectId],
    queryFn: () => getArtStylePresets(accessToken, projectId),
    staleTime: 0,
  })
  const configs = useQuery({
    queryKey: queryKeys.aiProviders.configs(accessToken),
    queryFn: () => getAiProviderConfigs(accessToken),
    enabled: Boolean(artStyleImageUrl),
  })
  const models = configs.data?.filter(model => model.enabled && model.modelType === 'TEXT') ?? []
  const selectedModel = models.find(model => model.id === modelId) ?? models.find(model => model.defaultConfig) ?? models[0]
  const analysis = useMutation({
    mutationFn: (id: number) => analyzeArtStyle(accessToken, artStyleImageUrl, id),
  })
  const busy = uploading || analysis.isPending
  useEffect(() => onBusyChange(busy), [busy, onBusyChange])

  const preset = presets.data?.find(item => item.key === artStyle)
  const custom = artStyle === CUSTOM_ART_STYLE
  const presetPrompt = preset?.imagePromptZh || preset?.description || ''
  const image = preset?.previewUrl || preset?.referenceImagePath
  const prompt = artStyleImagePrompt ?? (custom ? artStyleDescription : presetPrompt)
  const modified = preset && prompt !== presetPrompt

  function select(key: string) {
    if (key === artStyle) return
    analysis.reset()
    setPrevious(undefined)
    onChange({ artStyle: key, artStyleImagePrompt: undefined, artStyleDescription: '' })
  }

  function analyze() {
    if (!selectedModel) return
    analysis.mutate(selectedModel.id, {
      onSuccess: result => {
        setPrevious({ artStyle, artStyleDescription, artStyleImagePrompt, artStyleImageUrl })
        onChange({ artStyle: CUSTOM_ART_STYLE, artStyleImagePrompt: result, artStyleDescription: '' })
      },
    })
  }

  return (
    <fieldset disabled={analysis.isPending} aria-label="画面媒介" className="min-w-0 space-y-3 rounded-xl border border-white/[0.09] bg-[#141418] p-3">
      <div className="flex items-center justify-between gap-2">
        <span className="inline-flex items-center gap-1.5 text-xs font-medium">
          <Palette size={13} className="text-zinc-400" /> 画面媒介
        </span>
        <div role="group" aria-label="画面媒介来源" className="flex gap-1 rounded-lg border border-white/[0.08] bg-[#0b0b0d] p-0.5">
          <Button size="sm" variant={custom ? 'ghost' : 'default'} aria-pressed={!custom} className="h-6 px-2 text-[11px]"
            onClick={() => { if (custom) select('') }}>{t('projects.artStylePreset')}</Button>
          <Button size="sm" variant={custom ? 'default' : 'ghost'} aria-pressed={custom} className="h-6 px-2 text-[11px]"
            onClick={() => select(CUSTOM_ART_STYLE)}>{t('projects.artStyleCustom')}</Button>
        </div>
      </div>
      {!custom && (
        <>
          {presets.isPending ? <LoaderCircle className="size-4 animate-spin" /> : presets.isError ? (
            <p role="alert" className="text-xs text-red-300">画面媒介加载失败，请稍后重试。</p>
          ) : !presets.data.length ? (
            <p className="text-xs text-zinc-400">暂无启用的预设，可自定义画风。</p>
          ) : (
            <div className="flex flex-wrap gap-1.5">
              {presets.data.map(item => (
                <Button key={item.key} size="sm" variant={item === preset ? 'default' : 'outline'}
                  aria-pressed={item === preset} className="h-7 max-w-full gap-1 px-2.5 text-xs"
                  onClick={() => select(item === preset ? '' : item.key)}>
                  {item === preset && <Check size={12} />}
                  <span className="truncate">{item.name}{!item.enabled && ' · 已停用'}</span>
                </Button>
              ))}
            </div>
          )}
          {preset && (image || preset.description) && (
            <div className="flex items-center gap-3">
              {image && (
                <div className="relative h-16 w-24 shrink-0 overflow-hidden rounded-lg">
                  <MediaImage src={image} alt={preset.name + '示例图'} className="size-full object-cover" />
                  <span className="absolute bottom-0 left-0 rounded-tr-md bg-black/65 px-1.5 py-0.5 text-[10px]">仅示例</span>
                </div>
              )}
              <p className="text-xs leading-relaxed text-zinc-400">{preset.description}</p>
            </div>
          )}
        </>
      )}
      {(preset || custom) && (
        <div className="space-y-1.5 border-t border-white/[0.08] pt-2.5">
          <div className="flex min-h-6 flex-wrap items-center justify-between gap-1">
            <Label htmlFor="project-style-prompt" className="text-xs">{t('projects.field.artStyleImagePrompt')}</Label>
            {modified ? (
              <Button variant="ghost" size="sm" className="h-6 gap-1 px-1.5 text-[11px]"
                onClick={() => onChange({ artStyleImagePrompt: undefined })}>
                <RotateCcw size={12} /> 恢复预设
              </Button>
            ) : preset ? <span className="text-[11px] text-zinc-400">跟随预设</span> : previous && (
              <Button variant="ghost" size="sm" className="h-6 gap-1 px-1.5 text-[11px]"
                onClick={() => { onChange(previous); setPrevious(undefined) }}>
                <RotateCcw size={12} /> 撤销解析
              </Button>
            )}
          </div>
          <Textarea id="project-style-prompt" rows={3} value={prompt}
            maxLength={PROJECT_LIMITS.artStyleImagePrompt} className="min-h-20 text-xs leading-relaxed"
            placeholder="例如，细线勾勒，透明水彩薄涂，柔和明暗，简化细碎纹理。"
            onChange={event => onChange({
              artStyleImagePrompt: preset && event.target.value === presetPrompt ? undefined : event.target.value,
              artStyleDescription: event.target.value ? artStyleDescription : '',
            })}
            onBlur={() => { if (preset && !prompt.trim()) onChange({ artStyleImagePrompt: undefined }) }} />
          <p className="text-[11px] leading-relaxed text-zinc-400">新建角色、场景和道具图片时自动带入。修改只影响本项目，已有提示词保持不变。</p>
          {preset?.negativePromptZh && (
            <details className="text-[11px] leading-relaxed text-zinc-400">
              <summary className="cursor-pointer">随预设追加的排除项</summary>
              <p className="mt-1">{preset.negativePromptZh}</p>
            </details>
          )}
        </div>
      )}
      <details className="group border-t border-white/[0.08] pt-2.5" open={artStyleImageUrl ? true : undefined}>
        <summary className="flex cursor-pointer list-none items-center gap-1.5 text-xs font-medium text-zinc-200">
          <ImagePlus size={14} /> 从参考图提取画风
          <span className="text-[11px] font-normal text-zinc-500">可选</span>
          <ChevronDown size={13} className="ml-auto group-open:rotate-180" />
        </summary>
        <div className="mt-2 space-y-2">
          <p className="text-[11px] leading-relaxed text-zinc-400">
            解析后会填入自定义提示词。图片随项目保存，生图时勾选才会发送原图。
          </p>
          <ImageInput compact uploadOnly accessToken={accessToken} value={artStyleImageUrl}
            previewUrl={previewUrl} previewClassName="h-24" uploadSubDir="art-style-references"
            onUploadingChange={setUploading}
            onChange={url => {
              analysis.reset()
              setPrevious(undefined)
              onChange({ artStyleImageUrl: url })
            }} />
          {artStyleImageUrl && (
            <>
              <div className="flex items-center gap-2">
                <WorkspaceSelect label="画风解析模型" className="min-w-0 flex-1"
                  disabled={busy || !models.length} value={selectedModel?.id ?? 0}
                  options={models.map(model => ({ value: model.id, label: model.defaultModel || model.name, description: model.name }))}
                  placeholder={configs.isPending ? '加载模型中…' : '暂无可用文本模型'}
                  onChange={id => { setModelId(id); analysis.reset() }} />
                <Button size="sm" variant="secondary" disabled={busy || !selectedModel} onClick={analyze}>
                  {analysis.isPending ? <LoaderCircle size={13} className="animate-spin" /> : <Sparkles size={13} />}
                  {analysis.isPending ? '正在解析' : 'AI 解析画风'}
                </Button>
              </div>
              {analysis.isError || configs.isError ? (
                <p role="alert" className="text-[11px] text-red-300">{analysis.error?.message || '模型列表加载失败，请重试。'}</p>
              ) : (
                <p className="text-[11px] text-zinc-400">请选择支持图片输入的文本模型，参考图最大 8 MB。</p>
              )}
            </>
          )}
        </div>
      </details>
    </fieldset>
  )
}
