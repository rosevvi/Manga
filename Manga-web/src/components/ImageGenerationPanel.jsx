import { useEffect, useRef, useState } from 'react'
import { createManualRun } from '../api/creativeRunApi'
import { listImageGenerationOptions, listVideoGenerationOptions } from '../api/generationApi'
import { CREATIVE_OPERATION, CREATIVE_PERMISSION, CREATIVE_RESOURCE } from '../constants/creative'
import { DEFAULT_VIDEO_SETTINGS, IMAGE_PROMPT_MAX_LENGTH, IMAGE_SIZES, VIDEO_SECONDS_RANGE } from '../constants/generation'
import WorkspaceSelect from './WorkspaceSelect'
import { openCreativeTask } from './creativeTaskEvents'
import { imageProposalInstruction } from './changeSetPreview'
import './generation.css'

/** 镜头生成表单按媒体类型只列出对应用户配置，所有提交先审批。 */
export default function ImageGenerationPanel({
  accessToken, projectId, shots = [], selectedShot, mediaType = 'IMAGE', promptOverride, unsavedShot = false,
  videoSettings = DEFAULT_VIDEO_SETTINGS, onVideoSettingsChange,
}) {
  const video = mediaType === 'VIDEO'
  const { seconds, aspectRatio } = videoSettings
  const [options, setOptions] = useState([])
  const [optionKey, setOptionKey] = useState('')
  const [shotId, setShotId] = useState('')
  const [size, setSize] = useState(IMAGE_SIZES[0])
  const [localPrompt, setLocalPrompt] = useState('')
  const [runId, setRunId] = useState(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const scope = useRef(0)
  useEffect(() => {
    const expected = ++scope.current
    setOptions([]); setOptionKey(''); setError('')
    const listOptions = video ? listVideoGenerationOptions : listImageGenerationOptions
    listOptions(accessToken).then((items) => {
      if (scope.current !== expected) return
      const preferred = items.findIndex((item) => item.configId != null)
      setOptions(items); setOptionKey(items.length ? String(Math.max(0, preferred)) : '')
    }).catch((failure) => { if (scope.current === expected) setError(failure.message) })
    return () => { scope.current += 1 }
  }, [accessToken, projectId, video])
  useEffect(() => { setShotId(selectedShot ? String(selectedShot.id) : ''); setLocalPrompt(selectedShot?.content || selectedShot?.title || '') }, [selectedShot?.id])
  const prompt = promptOverride ?? localPrompt
  const selected = options[Number(optionKey)]
  const imageSizes = selected?.sizes?.length ? selected.sizes : IMAGE_SIZES
  const selectedSize = imageSizes.includes(size) ? size : imageSizes[0]
  /** 视频直接使用已选参数创建提案；图片保留 Director 提案流程。 */
  const submit = async (event) => {
    event.preventDefault()
    if (unsavedShot || busy || !selected || !shotId || !prompt.trim()) return
    const expected = scope.current
    setBusy(true); setError('')
    try {
      const [width, height] = selectedSize.split('x').map(Number)
      const imageParameters = { shotId: Number(shotId), provider: selected.provider, configId: selected.configId,
        model: selected.model, prompt: prompt.trim(), width, height }
      const videoParameters = { shotId: Number(shotId), configId: selected.configId, prompt: prompt.trim(), seconds, aspectRatio }
      const run = await createManualRun(accessToken, {
        requestId: globalThis.crypto.randomUUID(), projectId,
        operationType: video ? CREATIVE_OPERATION.GENERATE_SHOT_VIDEO : CREATIVE_OPERATION.GENERATE_SHOT_IMAGE,
        permissionPolicy: CREATIVE_PERMISSION.PROPOSE_CHANGES,
        target: { resourceType: CREATIVE_RESOURCE.STORYBOARD_SHOT, resourceId: Number(shotId) },
        instruction: video ? JSON.stringify(videoParameters) : imageProposalInstruction(imageParameters),
      })
      if (scope.current === expected) { setRunId(run.runId); openCreativeTask(run.runId, projectId) }
    } catch (failure) { if (scope.current === expected) setError(failure.message) }
    finally { if (scope.current === expected) setBusy(false) }
  }
  return <section className="image-generation-panel">
    <h3>{video ? '视频生成' : '图片生成'}</h3>
    <form className="image-generation-form" onSubmit={submit}>
      {!selectedShot && <div className="image-generation-field"><span>镜头：</span><WorkspaceSelect label="目标镜头" value={shotId} onChange={(id) => {
        setShotId(id)
        const shot = shots.find((item) => String(item.id) === String(id))
        setLocalPrompt(shot?.content || shot?.title || '')
      }} options={shots.map((shot) => ({ value: String(shot.id), label: `${shot.shotNumber} · ${shot.title}` }))} /></div>}
      <div className="image-generation-field">
        <span>模型：</span>
        <WorkspaceSelect label="模型" value={optionKey} onChange={setOptionKey}
          options={options.map((option, index) => ({ value: String(index), label: `${option.name} · ${option.model}` }))} />
      </div>
      {video ? <>
        <div className="image-generation-field">
          <span>画幅：</span>
          <WorkspaceSelect label="画幅" value={aspectRatio} onChange={(value) => onVideoSettingsChange({ aspectRatio: value })}
            options={['16:9', '9:16', '1:1', '4:3', '3:4', '21:9'].map((ratio) => ({ value: ratio, label: ratio }))} />
        </div>
        <label className="image-generation-field">
          <span>时长：</span>
          <span className="image-generation-duration">
            <input type="number" aria-label="时长（秒）" required min={VIDEO_SECONDS_RANGE.min} max={VIDEO_SECONDS_RANGE.max} value={seconds}
              onChange={(event) => onVideoSettingsChange({ seconds: Number(event.target.value) })} />
            <span>秒</span>
          </span>
        </label>
      </> : <div className="image-generation-field">
        <span>尺寸：</span>
        <WorkspaceSelect label="尺寸" value={selectedSize} onChange={setSize}
          options={imageSizes.map((value) => ({ value, label: value }))} />
      </div>}
      {promptOverride === undefined && <label className="image-generation-prompt">
        <span>提示词：</span>
        <textarea required rows={3} maxLength={IMAGE_PROMPT_MAX_LENGTH} value={localPrompt} onChange={(event) => setLocalPrompt(event.target.value)} />
      </label>}
      <small>{selected
        ? (video ? '生成单个 720P MP4。' : '生成单张 PNG。')
        : '请在 AI 配置页启用对应类型的模型。'}</small>
      {unsavedShot && <small>保存镜头修改后可生成视频。</small>}
      {!unsavedShot && promptOverride === '' && <small>请先在镜头详情中填写并保存视频提示词。</small>}
      <button className="workspace-primary" type="submit" disabled={unsavedShot || busy || !shotId || !prompt.trim() || !selected}>
        {busy ? '创建提案中…' : video ? '创建视频生成提案' : '创建图片生成提案'}
      </button>
    </form>
    {error && <p role="alert">{error}</p>}
    {runId && <button type="button" className="workspace-secondary" onClick={() => openCreativeTask(runId, projectId)}>查看生成任务</button>}
  </section>
}
