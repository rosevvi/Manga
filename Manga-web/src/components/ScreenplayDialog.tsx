import { useState } from 'react'
import { LoaderCircle, Plus, Trash2 } from 'lucide-react'
import type { ChapterProduction, Screenplay, ScreenplayChange, ScriptBlock, ScriptScene } from '@/api/screenplayApi'
import { Button } from './ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from './ui/dialog'
import { Input } from './ui/input'
import { Textarea } from './ui/textarea'
import { blockKinds, sceneKinds } from './ScreenplayPanel'
import useUnsavedChanges, { useDiscardChangesConfirmation } from './useUnsavedChanges'

const selectStyle = 'h-9 rounded-lg border border-white/10 bg-[#19191d] px-2 text-xs text-zinc-200'

function SceneFields({ scene, number, onChange }: {
  scene: ScriptScene
  number: number
  onChange: (scene: ScriptScene) => void
}) {
  const changeLine = (line: ScriptBlock) => onChange({
    ...scene, content: scene.content.map(item => item.id === line.id ? line : item),
  })
  const add = (type: ScriptBlock['type']) => onChange({
    ...scene, content: [...scene.content, {
      id: 'new:' + crypto.randomUUID(), text: '', type, speaker: null, emotion: null, origin: 'USER',
    }],
  })
  return (
    <section className="space-y-2 border-t border-white/10 pt-3">
      <div className="flex items-center gap-2">
        <span className="shrink-0 text-xs text-zinc-400">第 {number} 场</span>
        <Input aria-label="场次标题" required value={scene.title} onChange={e => onChange({ ...scene, title: e.target.value })} />
      </div>
      <div className="grid grid-cols-2 gap-2 sm:grid-cols-[1fr_1fr_auto]">
        <Input aria-label="时间" placeholder="时间" value={scene.time} onChange={e => onChange({ ...scene, time: e.target.value })} />
        <Input aria-label="地点" placeholder="地点" value={scene.location} onChange={e => onChange({ ...scene, location: e.target.value })} />
        <select aria-label="场次类型" className={selectStyle} value={scene.realityMode}
          onChange={e => onChange({ ...scene, realityMode: e.target.value as ScriptScene['realityMode'] })}>
          {Object.entries(sceneKinds).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select>
      </div>
      {scene.content.map(line => (
        <div key={line.id} className="space-y-2 rounded-xl bg-white/[0.03] p-2">
          <div className="flex flex-wrap items-center gap-2">
            <select aria-label="内容类型" className={selectStyle} value={line.type} onChange={e => {
              const type = e.target.value as ScriptBlock['type']
              changeLine(type === 'ACTION' ? { ...line, type, speaker: null, emotion: null } : { ...line, type })
            }}>
              {Object.entries(blockKinds).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
            </select>
            {line.type !== 'ACTION' && (
              <>
                <Input aria-label="说话人" placeholder="说话人" className="flex-1 basis-24"
                  required={line.type !== 'VOICEOVER'} value={line.speaker ?? ''}
                  onChange={e => changeLine({ ...line, speaker: e.target.value })} />
                <Input aria-label="语气" placeholder="语气" className="flex-1 basis-28" value={line.emotion ?? ''}
                  onChange={e => changeLine({ ...line, emotion: e.target.value })} />
              </>
            )}
            <Button size="sm" variant="ghost" className="ml-auto" aria-label="移除此段" disabled={scene.content.length < 2}
              onClick={() => onChange({ ...scene, content: scene.content.filter(item => item.id !== line.id) })}>
              <Trash2 size={13} />
            </Button>
          </div>
          <Textarea aria-label={blockKinds[line.type]} className="min-h-14" rows={2} required value={line.text}
            onChange={e => changeLine({ ...line, text: e.target.value })} />
        </div>
      ))}
      <div className="flex gap-2">
        <Button variant="outline" size="sm" onClick={() => add('ACTION')}><Plus size={13} />添加动作</Button>
        <Button variant="outline" size="sm" onClick={() => add('DIALOGUE')}><Plus size={13} />添加对白</Button>
      </div>
    </section>
  )
}

function submittedScript(script: Screenplay): Screenplay {
  return {
    ...script, scenes: script.scenes.map(scene => ({
      ...scene, content: scene.content.map(line => line.id.startsWith('new:') ? { ...line, id: '' } : line),
    })),
  }
}

interface ScreenplayDialogProps {
  original: ChapterProduction
  edit: boolean
  busy: boolean
  error: string
  onChange: (request: ScreenplayChange) => void
  onClose: () => void
}

/** 弹窗保留打开时的版本，避免后台刷新后用旧草稿覆盖新内容。 */
export default function ScreenplayDialog({ original, edit, busy, error, onChange, onClose }: ScreenplayDialogProps) {
  const [script, setScript] = useState(edit ? original.script : null)
  const [feedback, setFeedback] = useState('')
  const dirty = script ? script !== original.script : Boolean(feedback.trim())
  useUnsavedChanges(dirty)
  const confirmDiscard = useDiscardChangesConfirmation()
  const close = async () => {
    if (!busy && (!dirty || await confirmDiscard())) onClose()
  }
  const submit = () => {
    const expectedVersion = original.version
    onChange(script
      ? { action: 'save', expectedVersion, script: submittedScript(script) }
      : { action: 'render', expectedVersion, feedback: feedback.trim() || undefined })
  }

  return (
    <Dialog open onOpenChange={open => { if (!open) void close() }}>
      <DialogContent className={script ? 'max-w-2xl' : ''} closeLabel="关闭">
        <DialogHeader>
          <DialogTitle>{script ? '编辑优化剧本' : '优化剧本'}</DialogTitle>
          <DialogDescription>
            {script ? '保存后将使用这份优化稿制作，章节原文保持不变。'
              : '可指定需要调整的场次、动作和对白。留空将按项目的改编设置优化。'}
          </DialogDescription>
        </DialogHeader>
        <form className="flex min-h-0 flex-col gap-3" onSubmit={e => { e.preventDefault(); submit() }}>
          <fieldset className="min-w-0 space-y-3 overflow-y-auto overscroll-contain pr-1" disabled={busy}>
            {script ? (
              <>
                <label className="block space-y-1.5 text-xs text-zinc-400">
                  <span>章节摘要</span>
                  <Textarea value={script.synopsis} required onChange={e => setScript({ ...script, synopsis: e.target.value })} />
                </label>
                {script.scenes.map((scene, index) => (
                  <SceneFields key={scene.id} scene={scene} number={index + 1} onChange={next =>
                    setScript({ ...script, scenes: script.scenes.map(item => item.id === scene.id ? next : item) })} />
                ))}
              </>
            ) : (
              <>
                {original.edited && <p className="text-xs text-amber-200">当前优化稿含手动修改。优化成功后会使用新稿。</p>}
                <Textarea aria-label="优化要求" rows={4} maxLength={4000} placeholder="例如，只调整第 2 场的对白，保留人物身份悬念。"
                  value={feedback} onChange={event => setFeedback(event.target.value)} />
              </>
            )}
          </fieldset>
          {error && <p role="alert" className="text-xs text-red-300">{error}</p>}
          <DialogFooter>
            <Button variant="secondary" disabled={busy} onClick={() => void close()}>取消</Button>
            <Button type="submit" disabled={busy || (edit && !dirty)}>
              {busy && <LoaderCircle size={14} className="animate-spin" />}
              {script ? '保存优化稿' : '开始优化'}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
