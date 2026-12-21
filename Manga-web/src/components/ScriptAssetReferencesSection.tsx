import { useTranslation } from 'react-i18next'
import { Compass, Plus, X } from 'lucide-react'
import {
  ASSET_REFERENCE_ROLE_META,
  type AssetVisualReferenceItem,
  type ProjectReferenceVisualOption,
} from '@/types/worldVisualBible'
import ChapterAssetImage from './ChapterAssetImage'
import { cn } from '@/lib/utils'

export interface ResolvedAssetReference extends AssetVisualReferenceItem {
  option: ProjectReferenceVisualOption
}

interface ScriptAssetReferencesSectionProps {
  references: ResolvedAssetReference[]
  readOnly: boolean
  waiting: boolean
  canQuickAttachAnchor: boolean
  autoPrefillNotice: string
  onQuickAttachAnchor: () => void
  onCycleRole: (referenceVisualId: number) => void
  onRemoveReference: (referenceVisualId: number) => void
  onOpenPicker: () => void
}

/** 资产图片抽屉中的跨资产参考图网格、画风锚点快捷关联及角色标签切换区。 */
export default function ScriptAssetReferencesSection({
  references,
  readOnly,
  waiting,
  canQuickAttachAnchor,
  autoPrefillNotice,
  onQuickAttachAnchor,
  onCycleRole,
  onRemoveReference,
  onOpenPicker,
}: ScriptAssetReferencesSectionProps) {
  const { t } = useTranslation()

  return (
    <section aria-label={t('assetDrawer.refs.aria')} className="space-y-2.5 border-t border-white/[0.07] pt-3.5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="flex items-center gap-1.5 text-xs font-semibold text-zinc-200">
          <span>{t('assetDrawer.refs.title')}</span>
          <small className="text-zinc-500">{references.length}</small>
        </h3>
        {canQuickAttachAnchor && (
          <button
            type="button"
            disabled={waiting}
            onClick={onQuickAttachAnchor}
            className="inline-flex cursor-pointer items-center gap-1 rounded-md border border-amber-400/30 bg-amber-500/10 px-2 py-0.5 text-[11px] font-medium text-amber-200 transition-colors hover:bg-amber-500/20 disabled:opacity-45"
          >
            <Compass size={11} />
            <span>{t('assetDrawer.refs.attachAnchor')}</span>
          </button>
        )}
      </div>

      {autoPrefillNotice && (
        <p className="rounded-lg border border-emerald-400/20 bg-emerald-500/[0.07] px-2.5 py-1.5 text-[11px] text-emerald-200">
          {autoPrefillNotice}
        </p>
      )}

      <div className="grid grid-cols-3 gap-2.5 sm:grid-cols-4">
        {references.map(({ referenceVisualId, role, option }) => {
          const roleMeta = ASSET_REFERENCE_ROLE_META[role] || ASSET_REFERENCE_ROLE_META.SUBJECT
          return (
            <div
              key={referenceVisualId}
              className="group/ref relative flex flex-col gap-1.5 rounded-xl border border-white/[0.08] bg-[#16161a] p-1.5"
            >
              <span className="relative grid aspect-[4/3] w-full place-items-center overflow-hidden rounded-lg bg-[#0d0d10]">
                <ChapterAssetImage
                  preview={{ src: option.previewUrl }}
                  alt={`${option.assetName} · ${option.visualName}`}
                  compact
                />
                {!readOnly && (
                  <button
                    type="button"
                    aria-label={t('assetDrawer.refs.removeAria', { name: option.assetName })}
                    disabled={waiting}
                    onClick={() => onRemoveReference(referenceVisualId)}
                    className="absolute right-1 top-1 inline-flex h-4 w-4 cursor-pointer items-center justify-center rounded bg-black/75 text-zinc-300 opacity-0 transition-opacity hover:bg-black hover:text-white group-hover/ref:opacity-100"
                  >
                    <X size={10} />
                  </button>
                )}
              </span>
              <span className="truncate text-[11px] font-medium text-zinc-200">{option.assetName}</span>
              <span className="-mt-1 truncate text-[10px] text-zinc-500">{option.visualName}</span>
              {readOnly ? (
                <span className={cn('truncate rounded border px-1.5 py-0.5 text-center text-[10px] font-medium', roleMeta.badgeClassName)}>
                  {roleMeta.shortLabel}
                </span>
              ) : (
                <button
                  type="button"
                  disabled={waiting}
                  title={t('assetDrawer.refs.cycleRoleTitle', { hint: roleMeta.hint })}
                  onClick={() => onCycleRole(referenceVisualId)}
                  className={cn(
                    'w-full cursor-pointer truncate rounded-md border px-1.5 py-0.5 text-center text-[10px] font-medium transition-opacity hover:opacity-90 disabled:opacity-50',
                    roleMeta.badgeClassName,
                  )}
                >
                  {roleMeta.shortLabel} ↻
                </button>
              )}
            </div>
          )
        })}

        {!readOnly && (
          <button
            type="button"
            aria-haspopup="dialog"
            disabled={waiting}
            onClick={onOpenPicker}
            className="flex aspect-[4/3] cursor-pointer flex-col items-center justify-center gap-1.5 self-start rounded-xl border border-dashed border-white/[0.15] bg-[#141418] text-xs text-zinc-400 transition-colors hover:border-white/[0.3] hover:text-zinc-100 disabled:opacity-45"
          >
            <Plus size={17} aria-hidden="true" />
            <span>{t('assetDrawer.refs.selectBtn')}</span>
          </button>
        )}
      </div>

      {readOnly && !references.length && (
        <p className="text-xs text-zinc-500">{t('assetDrawer.refs.empty')}</p>
      )}
    </section>
  )
}
