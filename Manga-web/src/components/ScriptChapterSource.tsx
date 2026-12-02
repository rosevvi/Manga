import type { ChangeEvent, ReactNode } from 'react'
import { BookOpen, FileText, LayoutGrid, LoaderCircle, Pencil, Save, Trash2, X } from 'lucide-react'
import { PROJECT_LIMITS } from '@/constants/project'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { Badge } from '@/components/ui/badge'

interface ScriptChapterSourceProps {
  chapter: { chapterNumber?: number | null; title?: string }
  ready: boolean
  title: string
  text: string
  editing: boolean
  busy: boolean
  dirty: boolean
  onOverview: () => void
  onImport: (event: ChangeEvent<HTMLInputElement>) => void
  onToggleEditing: () => void
  onDelete: () => void
  onSave: () => void
  onTitleChange: (value: string) => void
  onTextChange: (value: string) => void
  children?: ReactNode
}

/** 在章节概览的中间栏阅读原文，进入编辑后在同一位置展示输入框（Obsidian 纯黑卡片）。 */
export default function ScriptChapterSource({
  chapter,
  ready,
  title,
  text,
  editing,
  busy,
  dirty,
  onOverview,
  onImport,
  onToggleEditing,
  onDelete,
  onSave,
  onTitleChange,
  onTextChange,
  children,
}: ScriptChapterSourceProps) {
  const editLabel = editing ? '取消编辑' : '编辑章节'
  const canSave = Boolean(editing && dirty && title.trim() && text.trim())

  return (
    <section
      aria-label="剧本原文"
      className="flex min-w-0 flex-1 flex-col gap-3.5 rounded-2xl border border-white/[0.08] bg-[#111113] p-4 lg:min-h-0 lg:overflow-y-auto lg:overscroll-contain"
    >
      <header className="flex flex-wrap items-start justify-between gap-3 border-b border-white/[0.08] pb-3.5">
        <div className="min-w-0 flex-1 space-y-1.5">
          <div className="flex flex-wrap items-center gap-2">
            {chapter.chapterNumber != null && (
              <Badge variant="secondary" className="text-[10px]">
                第 {chapter.chapterNumber} 章
              </Badge>
            )}
            {editing && dirty && (
              <Badge variant="warning" className="text-[10px]">
                有未保存的修改
              </Badge>
            )}
          </div>
          <h2 className="text-lg font-semibold text-zinc-50">
            {editing ? (
              <Input
                aria-label="章节标题"
                placeholder="章节标题"
                autoFocus
                maxLength={PROJECT_LIMITS.chapterTitle}
                value={title}
                disabled={busy}
                onChange={(event) => onTitleChange(event.target.value)}
                className="text-base font-semibold"
              />
            ) : (
              chapter.title
            )}
          </h2>
        </div>

        <div className="flex items-center gap-1.5">
          <Button variant="ghost" size="icon" aria-label="查看概览" title="查看概览" disabled={busy} onClick={onOverview}>
            <LayoutGrid size={15} />
          </Button>
          <label
            title="导入剧本"
            className="inline-flex h-8 w-8 cursor-pointer items-center justify-center rounded-lg text-zinc-400 transition-colors hover:bg-white/[0.06] hover:text-zinc-100"
          >
            <FileText size={15} aria-hidden="true" />
            <input
              type="file"
              aria-label="导入剧本"
              disabled={busy}
              accept=".txt,.md,text/plain,text/markdown"
              onChange={onImport}
              className="sr-only"
            />
          </label>
          <Button
            variant="ghost"
            size="icon"
            aria-label="删除章节"
            title="删除章节"
            disabled={!ready || busy || editing}
            onClick={onDelete}
            className="hover:bg-red-500/12 hover:text-red-300"
          >
            <Trash2 size={15} />
          </Button>
          <Button
            variant="ghost"
            size="icon"
            aria-label={editLabel}
            title={editLabel}
            disabled={!ready || busy}
            onClick={onToggleEditing}
          >
            {editing ? <X size={16} /> : <Pencil size={15} />}
          </Button>
          <Button
            variant={canSave ? 'default' : 'secondary'}
            size="icon"
            aria-label="保存章节"
            title="保存章节"
            disabled={!ready || busy || !canSave}
            onClick={onSave}
          >
            <Save size={15} />
          </Button>
        </div>
      </header>

      {children}

      {ready ? (
        <dl className="space-y-2.5">
          <div className="space-y-2">
            <dt className="flex items-center gap-1.5 text-xs font-medium text-zinc-400">
              <BookOpen size={14} aria-hidden="true" />
              <span>正文</span>
              <small className="ml-auto tabular-nums text-zinc-500">{text.length} 字</small>
            </dt>
            <dd>
              {editing ? (
                <Textarea
                  aria-label="正文"
                  rows={16}
                  value={text}
                  disabled={busy}
                  placeholder="在这里写下故事…"
                  onChange={(event) => onTextChange(event.target.value)}
                  className="min-h-[360px] text-[14px] leading-7"
                />
              ) : (
                <div className="min-h-[240px] whitespace-pre-wrap rounded-xl border border-white/[0.06] bg-[#0d0d10] p-4 text-[14px] leading-7 text-zinc-200">
                  {text || <span className="text-zinc-500">暂无正文</span>}
                </div>
              )}
            </dd>
          </div>
        </dl>
      ) : (
        <div role="status" className="flex items-center justify-center gap-2 py-12 text-xs text-zinc-400">
          <LoaderCircle size={15} className="animate-spin" />
          <span>正在加载剧本…</span>
        </div>
      )}
    </section>
  )
}
