import type { Screenplay } from '@/api/screenplayApi'

export const sceneKinds = { PHYSICAL: '实景', ILLUSION: '幻境', DREAM: '梦境', FLASHBACK: '回忆', INNER_SPACE: '意识空间' }
export const blockKinds = { ACTION: '动作', DIALOGUE: '对白', INNER_MONOLOGUE: '内心独白', VOICEOVER: '旁白' }
const origins = { SOURCE: '原文', AI: 'AI 编剧', USER: '手动编辑' }

export default function ScreenplayPanel({ script }: { script: Screenplay }) {
  return (
    <div className="space-y-3">
      {script.scenes.map((scene, index) => (
        <section key={scene.id} className="space-y-3 break-words rounded-xl border border-white/[0.06] bg-[#0d0d10] p-4 text-sm leading-7 text-zinc-200">
          <header className="space-y-1 border-b border-white/[0.07] pb-2">
            <h3 className="flex items-baseline gap-2 font-semibold text-zinc-100">
              <span className="text-xs font-medium tabular-nums text-zinc-500">{String(index + 1).padStart(2, '0')}</span>
              {scene.title}
            </h3>
            <p className="text-xs text-zinc-400">
              {[scene.time, scene.location, sceneKinds[scene.realityMode]].filter(Boolean).join(' · ')}
            </p>
          </header>
          {scene.content.map(line => (
            <div key={line.id} className="flex items-start gap-2">
              <div className={line.type === 'ACTION' ? 'min-w-0 flex-1' : 'min-w-0 flex-1 border-l-2 border-amber-300/25 pl-3'}>
                {line.type !== 'ACTION' && (
                  <p className="flex flex-wrap items-baseline gap-x-2 text-xs font-medium text-amber-200/90">
                    {line.speaker}
                    {line.type !== 'DIALOGUE' && <span>{blockKinds[line.type]}</span>}
                    {line.emotion && <span className="font-normal text-zinc-400">{line.emotion}</span>}
                  </p>
                )}
                <p className="whitespace-pre-wrap">{line.text}</p>
              </div>
              <span className="shrink-0 rounded bg-white/[0.045] px-1.5 text-[10px] leading-5 text-zinc-400">
                {origins[line.origin]}
              </span>
            </div>
          ))}
          {(scene.source || scene.addition) && (
            <details className="space-y-1.5 text-xs leading-relaxed text-zinc-400">
              <summary className="cursor-pointer hover:text-zinc-200">原文与改编说明</summary>
              {scene.source && <blockquote className="whitespace-pre-wrap border-l-2 border-white/10 pl-2">{scene.source}</blockquote>}
              {scene.addition && <p className="whitespace-pre-wrap">{scene.addition}</p>}
            </details>
          )}
        </section>
      ))}
    </div>
  )
}
