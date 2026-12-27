import { useState } from 'react'
import { Download } from 'lucide-react'
import { getGeneratedMediaDownload } from '@/api/generationApi'
import { resolveMediaUrl } from '@/api/mediaUrl'
import MediaImage from './MediaImage'
import { Dialog, DialogContent, DialogFooter, DialogTitle } from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'

interface GeneratedMediaPreviewProps {
  accessToken: string
  job: { jobId: string | number }
  src?: string | null
}

/** 媒体原地预览；下载按钮单独向服务端申请附件地址。 */
export default function GeneratedMediaPreview({
  accessToken,
  job,
  src,
}: GeneratedMediaPreviewProps) {
  const [expanded, setExpanded] = useState(false)
  const [downloading, setDownloading] = useState(false)
  const [error, setError] = useState('')
  const previewUrl = resolveMediaUrl(src)
  const label = '生成的资产图片'

  const download = async () => {
    setDownloading(true)
    setError('')
    try {
      const result = await getGeneratedMediaDownload(accessToken, job.jobId)
      const url = resolveMediaUrl(result.url)
      if (!url) throw new Error('下载地址不可用，请重新加载产物')
      let objectUrl: string | undefined
      if (result.url.startsWith('/') && !result.url.startsWith('//') && new URL(url).origin !== window.location.origin) {
        const response = await fetch(url)
        if (!response.ok) throw new Error('下载失败，请稍后重试')
        objectUrl = URL.createObjectURL(await response.blob())
      }
      const anchor = document.createElement('a')
      anchor.href = objectUrl || url
      anchor.download = `asset-${job.jobId}.png`
      anchor.rel = 'noreferrer'
      document.body.appendChild(anchor)
      anchor.click()
      anchor.remove()
      if (objectUrl) window.setTimeout(() => URL.revokeObjectURL(objectUrl), 1000)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      setDownloading(false)
    }
  }

  return (
    <div className="w-full max-w-[380px] space-y-2">
      <button
        type="button"
        aria-label="打开图片预览"
        disabled={!previewUrl}
        onClick={() => setExpanded(true)}
        className="grid min-h-40 w-full cursor-pointer place-items-center overflow-hidden rounded-2xl border border-white/[0.1] bg-[#0b0b0d] shadow-[0_12px_32px_rgba(0,0,0,0.4)] transition-colors hover:border-white/[0.24] disabled:cursor-default"
      >
        <MediaImage
          src={src}
          alt={label}
          showErrorText
          className="max-h-[360px] w-full object-contain"
        />
      </button>
      <div className="flex flex-wrap items-center gap-1.5">
        <Button
          variant="ghost"
          size="sm"
          disabled={downloading}
          onClick={() => { void download() }}
          className="h-7 rounded-lg border border-white/[0.08] bg-white/[0.03] px-2.5 text-[11px] text-zinc-300 hover:border-white/[0.18] hover:bg-white/[0.08] hover:text-white"
        >
          <Download size={12} />
          <span>{downloading ? '准备下载…' : '下载图片'}</span>
        </Button>
      </div>
      <Dialog open={expanded} onOpenChange={setExpanded}>
        <DialogContent closeLabel="关闭图片预览" className="max-w-3xl p-5">
          <DialogTitle className="text-sm font-medium text-zinc-200">{label}</DialogTitle>
          <div className="overflow-hidden rounded-xl border border-white/[0.08] bg-black">
            <MediaImage src={src} alt={label} showErrorText className="max-h-[70vh] w-full object-contain" />
          </div>
          {error && <p role="alert" className="text-xs text-red-300">{error}</p>}
          <DialogFooter>
            <Button variant="secondary" size="sm" disabled={downloading} onClick={() => { void download() }}>
              <Download size={13} />
              <span>下载图片</span>
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {error && !expanded && <p role="alert" className="text-xs text-red-300">{error}</p>}
    </div>
  )
}
