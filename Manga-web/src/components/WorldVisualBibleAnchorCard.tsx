import { useTranslation } from 'react-i18next'
import { ImageOff, Star, Trash2 } from 'lucide-react'
import type { WorldVisualBibleResponse } from '@/types/worldVisualBible'
import ChapterAssetImage from './ChapterAssetImage'
import { Button } from '@/components/ui/button'

interface WorldVisualBibleAnchorCardProps {
  snapshot: WorldVisualBibleResponse | null
  busy: boolean
  onClearAnchor: () => void
}

/** 项目级画风锚点图展示与清除卡片。 */
export default function WorldVisualBibleAnchorCard({
  snapshot,
  busy,
  onClearAnchor,
}: WorldVisualBibleAnchorCardProps) {
  const { t } = useTranslation()

  return (
    <section className="space-y-2.5 rounded-xl border border-white/[0.08] bg-[#151519] p-3.5">
      <div className="flex items-center justify-between gap-2">
        <h3 className="inline-flex items-center gap-1.5 text-xs font-semibold text-zinc-100">
          <Star size={13} className="text-amber-300" />
          <span>{t('worldBible.anchor.title')}</span>
        </h3>
        {snapshot?.styleAnchorVisualId && (
          <Button
            type="button"
            variant="ghost"
            size="sm"
            disabled={busy}
            onClick={onClearAnchor}
            className="h-7 px-2 text-[11px] text-zinc-400 hover:bg-red-500/12 hover:text-red-300"
          >
            <Trash2 size={12} />
            <span>{t('worldBible.anchor.clearBtn')}</span>
          </Button>
        )}
      </div>

      {snapshot?.styleAnchorVisualId && snapshot.styleAnchorPreviewUrl ? (
        <div className="flex items-center gap-3 rounded-xl border border-amber-400/25 bg-amber-500/[0.05] p-2.5">
          <div className="relative h-16 w-24 shrink-0 overflow-hidden rounded-lg border border-white/[0.1] bg-[#0b0b0d]">
            <ChapterAssetImage
              preview={{ src: snapshot.styleAnchorPreviewUrl }}
              alt={snapshot.styleAnchorAssetName || t('worldBible.anchor.altFallback')}
              compact
            />
          </div>
          <div className="min-w-0 flex-1 space-y-0.5">
            <strong className="block truncate text-xs font-semibold text-zinc-100">
              {snapshot.styleAnchorAssetName}
              {snapshot.styleAnchorVisualName ? ` · ${snapshot.styleAnchorVisualName}` : ''}
            </strong>
            <p className="text-[11px] leading-relaxed text-zinc-400">
              {t('worldBible.anchor.activeHint')}
            </p>
          </div>
        </div>
      ) : (
        <div className="flex items-center gap-2.5 rounded-xl border border-dashed border-white/[0.1] bg-[#101014] px-3 py-2.5 text-[11px] text-zinc-400">
          <ImageOff size={15} className="shrink-0 text-zinc-600" />
          <span>{t('worldBible.anchor.emptyHint')}</span>
        </div>
      )}
    </section>
  )
}
