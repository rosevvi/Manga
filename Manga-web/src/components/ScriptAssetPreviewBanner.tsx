import { useTranslation } from 'react-i18next'
import { Image as ImageIcon, LoaderCircle, Maximize2 } from 'lucide-react'
import ChapterAssetImage from './ChapterAssetImage'
import type { ChapterVisualItem } from './scriptChapterAssetImages'

interface ScriptAssetPreviewBannerProps {
  image?: ChapterVisualItem | null
  waiting: boolean
  onExpandPreview: () => void
}

/** 资产图片抽屉顶部的预览图横幅、加载态遮罩与放大查看触发按钮。 */
export default function ScriptAssetPreviewBanner({
  image,
  waiting,
  onExpandPreview,
}: ScriptAssetPreviewBannerProps) {
  const { t } = useTranslation()

  return (
    <figure className="overflow-hidden rounded-xl border border-white/[0.08] bg-[#0a0a0c]">
      <div className="group/preview relative grid h-44 w-full place-items-center overflow-hidden sm:h-52">
        {image?.preview ? (
          <>
            <button
              type="button"
              aria-label={t('assetDrawer.preview.zoomAria')}
              onClick={onExpandPreview}
              className="relative h-full w-full cursor-zoom-in focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
            >
              <ChapterAssetImage
                preview={image.preview}
                alt={image.label}
                busy={waiting}
                busyLabel={t('assetDrawer.preview.generating')}
                className="object-contain"
              />
            </button>
            <button
              type="button"
              aria-label={t('assetDrawer.preview.zoomTitle')}
              title={t('assetDrawer.preview.zoomTitle')}
              onClick={onExpandPreview}
              className="absolute right-2.5 top-2.5 z-10 inline-flex h-8 w-8 cursor-pointer items-center justify-center rounded-lg border border-white/[0.16] bg-black/65 text-zinc-200 shadow-lg backdrop-blur-md transition-all hover:scale-105 hover:border-white/[0.35] hover:bg-black/85 hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
            >
              <Maximize2 size={14} aria-hidden="true" />
            </button>
          </>
        ) : waiting ? (
          <span role="status" className="inline-flex flex-col items-center gap-2 text-xs text-amber-300">
            <LoaderCircle size={24} aria-hidden="true" className="animate-spin" />
            {t('assetDrawer.preview.generating')}
          </span>
        ) : (
          <span className="inline-flex flex-col items-center gap-2 text-xs text-zinc-500">
            <ImageIcon size={24} aria-hidden="true" />
            {t('assetDrawer.preview.pending')}
          </span>
        )}
      </div>
    </figure>
  )
}
