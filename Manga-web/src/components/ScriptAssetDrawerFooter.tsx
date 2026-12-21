import { useTranslation } from 'react-i18next'
import { Compass, Copy, LoaderCircle, RotateCw, Star, Trash2 } from 'lucide-react'
import { PROMPT_LANGUAGE, type PromptLanguage } from '@/api/promptDraftApi'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'

interface ScriptAssetDrawerFooterProps {
  creating: boolean
  waiting: boolean
  translating: boolean
  hasPreview: boolean
  hasDeleteHandler: boolean
  canGenerate: boolean
  activePromptText: string
  promptLanguage: PromptLanguage
  isCurrentStyleAnchor: boolean
  isCurrentPrimary: boolean
  status: string
  error: string
  onDelete: () => void
  onCopyPrompt: () => void
  onGenerate: () => void
  onToggleStyleAnchor: () => void
  onSaveDraft: () => void
  onSetPrimary: () => void
}

/** 资产图片抽屉底部状态栏与生成、画风锚点、基准图、删除操作栏。 */
export default function ScriptAssetDrawerFooter({
  creating,
  waiting,
  translating,
  hasPreview,
  hasDeleteHandler,
  canGenerate,
  activePromptText,
  promptLanguage,
  isCurrentStyleAnchor,
  isCurrentPrimary,
  status,
  error,
  onDelete,
  onCopyPrompt,
  onGenerate,
  onToggleStyleAnchor,
  onSaveDraft,
  onSetPrimary,
}: ScriptAssetDrawerFooterProps) {
  const { t } = useTranslation()

  return (
    <footer className="space-y-2 border-t border-white/[0.08] bg-[#111113] px-5 py-3.5">
      {status && <span role="status" className="block text-xs text-emerald-400">{status}</span>}
      {error && (
        <p role="alert" className="rounded-lg border border-red-500/30 bg-red-500/10 px-3 py-1.5 text-xs text-red-300">
          {error}
        </p>
      )}
      <div className="flex flex-wrap items-center justify-end gap-2">
        {!creating && hasDeleteHandler && (
          <Button
            type="button"
            variant="ghost"
            size="sm"
            disabled={waiting}
            onClick={onDelete}
            className="mr-auto text-zinc-400 hover:bg-red-500/12 hover:text-red-300"
          >
            <Trash2 size={13} />
            <span>{t('assetDrawer.footer.deleteBtn')}</span>
          </Button>
        )}
        <span
          className={
            promptLanguage === PROMPT_LANGUAGE.ZH
              ? 'rounded-md border border-emerald-500/30 bg-emerald-500/10 px-2 py-1 text-[10px] font-medium text-emerald-300'
              : 'rounded-md border border-white/[0.1] bg-white/[0.04] px-2 py-1 text-[10px] text-zinc-400'
          }
        >
          {promptLanguage === PROMPT_LANGUAGE.ZH
            ? t('assetDrawer.footer.langZh')
            : t('assetDrawer.footer.langEn')}
        </span>
        <Button variant="outline" size="sm" disabled={!activePromptText} onClick={onCopyPrompt}>
          <Copy size={13} />
          <span>{t('assetDrawer.footer.copyPrompt')}</span>
        </Button>
        <Button
          variant="secondary"
          size="sm"
          disabled={waiting || translating || !canGenerate || !activePromptText}
          onClick={onGenerate}
        >
          {waiting ? <LoaderCircle size={13} className="animate-spin" /> : <RotateCw size={13} />}
          <span>
            {waiting
              ? t('assetDrawer.footer.generating')
              : hasPreview
                ? t('assetDrawer.footer.regenerate')
                : t('assetDrawer.footer.generate')}
          </span>
        </Button>
        {!creating && hasPreview && (
          <Button
            type="button"
            variant="outline"
            size="sm"
            disabled={waiting}
            onClick={onToggleStyleAnchor}
            className={cn(
              isCurrentStyleAnchor
                ? 'border-amber-400/40 bg-amber-500/15 text-amber-200 hover:bg-amber-500/25'
                : 'border-white/[0.12] text-zinc-200 hover:border-amber-400/35 hover:text-amber-200',
            )}
          >
            <Compass size={13} />
            <span>
              {isCurrentStyleAnchor
                ? t('assetDrawer.footer.anchorActive')
                : t('assetDrawer.footer.setAnchor')}
            </span>
          </Button>
        )}
        {creating ? (
          <Button size="sm" disabled={waiting} onClick={onSaveDraft}>
            {t('assetDrawer.footer.saveDraft')}
          </Button>
        ) : (
          <Button
            size="sm"
            disabled={waiting || !hasPreview || isCurrentPrimary}
            onClick={onSetPrimary}
          >
            <Star size={13} />
            <span>
              {isCurrentPrimary
                ? t('assetDrawer.footer.primaryActive')
                : t('assetDrawer.footer.setPrimary')}
            </span>
          </Button>
        )}
      </div>
    </footer>
  )
}
