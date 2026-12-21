import { useTranslation } from 'react-i18next'
import { Mountain } from 'lucide-react'
import type { SceneTopologyItem } from '@/types/worldVisualBible'
import ChapterAssetImage from './ChapterAssetImage'
import { cn } from '@/lib/utils'

interface WorldVisualBibleTopologySectionProps {
  scenes: SceneTopologyItem[]
}

/** 项目场景空间拓扑（母子场景关系与方位说明）总览网格。 */
export default function WorldVisualBibleTopologySection({
  scenes,
}: WorldVisualBibleTopologySectionProps) {
  const { t } = useTranslation()

  return (
    <section className="space-y-2.5 border-t border-white/[0.08] pt-4">
      <div className="flex items-center justify-between gap-2">
        <h3 className="inline-flex items-center gap-1.5 text-xs font-semibold text-zinc-200">
          <Mountain size={13} className="text-zinc-400" />
          <span>{t('worldBible.topology.title')}</span>
          <small className="font-normal text-zinc-500">{scenes.length}</small>
        </h3>
        <span className="text-[11px] text-zinc-500">{t('worldBible.topology.hint')}</span>
      </div>

      {scenes.length > 0 ? (
        <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
          {scenes.map((scene) => (
            <div
              key={scene.assetId}
              className="flex items-start gap-2.5 rounded-xl border border-white/[0.07] bg-[#141418] p-2.5"
            >
              <div className="relative h-12 w-16 shrink-0 overflow-hidden rounded-lg border border-white/[0.08] bg-[#0b0b0d]">
                <ChapterAssetImage
                  preview={scene.previewUrl ? { src: scene.previewUrl } : null}
                  alt={scene.displayName}
                  compact
                />
              </div>
              <div className="min-w-0 flex-1 space-y-1">
                <div className="flex flex-wrap items-center gap-1.5">
                  <strong className="truncate text-xs font-medium text-zinc-100">{scene.displayName}</strong>
                  <span
                    className={cn(
                      'inline-flex items-center rounded border px-1.5 py-0.5 text-[10px] font-medium',
                      scene.parentAssetName
                        ? 'border-emerald-400/25 bg-emerald-500/10 text-emerald-200'
                        : 'border-white/[0.1] bg-white/[0.05] text-zinc-300',
                    )}
                  >
                    {scene.parentAssetName
                      ? t('worldBible.topology.parentTag', { parent: scene.parentAssetName })
                      : t('worldBible.topology.rootTag')}
                  </span>
                </div>
                {scene.spatialRelation && (
                  <p className="line-clamp-2 text-[11px] leading-snug text-zinc-400">
                    {scene.spatialRelation}
                  </p>
                )}
              </div>
            </div>
          ))}
        </div>
      ) : (
        <p className="rounded-xl border border-dashed border-white/[0.08] py-4 text-center text-xs text-zinc-500">
          {t('worldBible.topology.empty')}
        </p>
      )}
    </section>
  )
}
