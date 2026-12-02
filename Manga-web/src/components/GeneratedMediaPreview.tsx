import { useState } from 'react'
import { Download } from 'lucide-react'
import { getGeneratedMediaDownload } from '@/api/generationApi'
import { resolveMediaUrl } from '@/api/mediaUrl'
import MediaImage from './MediaImage'
import { Dialog, DialogContent, DialogFooter, DialogTitle } from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'

interface GeneratedMediaPreviewProps {
  accessToken: string
  job: { jobId: string | number; shotId?: number | null }
  src?: string | null
  video?: boolean
}

/** 媒体原地预览；下载按钮单独向服务端申请附件地址。 */
export default function GeneratedMediaPreview({
  accessToken,
  job,
  src,
  video = false,
}: GeneratedMediaPreviewProps) {
  const [expanded, setExpanded] = useState(false)
  const [downloading, setDownloading] = useState(false)
  const [error, setError] = useState('')
  const previewUrl = resolveMediaUrl(src)
  const label = job.shotId == null ? '生成的资产图片' : `镜头 ${job.shotId} 的生成${video ? '视频' : '图片'}`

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
      anchor.download = `shot-${job.shotId}.${video ? 'mp4' : 'png'}`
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
    <div className="space-y-2.5">
      {video ? (
        previewUrl ? (
          <div className="overflow-hidden rounded-xl border border-white/[0.1] bg-black">
            <video
              controls
              playsInline
              preload="metadata"
              aria-label={label}
              src={previewUrl}
              className="aspect-video w-full bg-black object-contain"
            />
          </div>
        ) : (
          <p role="status" className="rounded-xl border border-white/[0.08] bg-[#16161a] py-8 text-center text-xs text-zinc-500">
            视频预览不可用
          </p>
        )
      ) : (
        <button
          type="button"
          aria-label="打开图片预览"
          disabled={!previewUrl}
          onClick={() => setExpanded(true)}
          className="grid min-h-32 w-full cursor-pointer place-items-center overflow-hidden rounded-xl border border-white/[0.1] bg-[#0b0b0d] transition-colors hover:border-white/[0.24] disabled:cursor-default"
        >
          <MediaImage src={src} alt={label} showErrorText className="max-h-60 w-full object-contain" />
        </button>
      )}

      <Button variant="secondary" size="sm" disabled={downloading} onClick={() => { void download() }} className="w-full">
        <Download size={13} />
        <span>{downloading ? '准备下载…' : video ? '下载视频' : '下载图片'}</span>
      </Button>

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
