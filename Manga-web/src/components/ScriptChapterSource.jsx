import { BookOpen, FileText, LayoutGrid, LoaderCircle, Pencil, Save, Trash2, X } from 'lucide-react'
import { PROJECT_LIMITS } from '../constants/project'
import './script-chapter-source.css'

/** 在章节概览的中间栏阅读原文，进入编辑后在同一位置展示输入框。 */
export default function ScriptChapterSource({ chapter, ready, title, text, editing, busy, dirty,
  onOverview, onImport, onToggleEditing, onDelete, onSave, onTitleChange, onTextChange, children }) {
  const editLabel = editing ? '取消编辑' : '编辑章节'
  const canSave = editing && dirty && title.trim() && text.trim()
  return <section className="project-content-panel script-source script-source-compact" aria-label="剧本原文">
    <header className="shot-detail-heading">
      <div>
        <div className="shot-detail-kicker">
          {chapter.chapterNumber != null && <small className="shot-detail-number">第 {chapter.chapterNumber} 章</small>}
          {editing && dirty && <small className="shot-detail-draft">有未保存的修改</small>}
        </div>
        <h2>{editing
          ? <input className="shot-inline-title" aria-label="章节标题" placeholder="章节标题" autoFocus
            maxLength={PROJECT_LIMITS.chapterTitle} value={title} disabled={busy} onChange={(event) => onTitleChange(event.target.value)} />
          : chapter.title}</h2>
      </div>
      <div className="workbench-action-row shot-detail-actions">
        <button type="button" className="workbench-icon-button" aria-label="查看概览" title="查看概览"
          disabled={busy} onClick={onOverview}><LayoutGrid size={15} /></button>
        <label className="workbench-icon-button chapter-import-label" title="导入剧本">
          <FileText size={15} aria-hidden="true" />
          <input type="file" aria-label="导入剧本" disabled={busy} accept=".txt,.md,text/plain,text/markdown" onChange={onImport} />
        </label>
        <button type="button" className="workbench-icon-button" aria-label="删除章节" title="删除章节"
          disabled={!ready || busy || editing} onClick={onDelete}><Trash2 size={15} /></button>
        <button type="button" className="workbench-icon-button" aria-label={editLabel} title={editLabel}
          disabled={!ready || busy} onClick={onToggleEditing}>{editing ? <X size={16} /> : <Pencil size={15} />}</button>
        <button type="button" className="workbench-icon-button shot-save-button" aria-label="保存章节" title="保存章节"
          disabled={!ready || busy || !canSave} onClick={onSave}><Save size={16} /></button>
      </div>
    </header>
    {children}
    {ready ? <dl className="shot-reading shot-reading-text">
      <div>
        <dt><BookOpen size={15} aria-hidden="true" />正文
          <small className="chapter-source-count">{text.length} 字</small></dt>
        <dd className={editing ? 'shot-inline-text' : text ? undefined : 'shot-reading-empty'}>
          {editing ? <>
            <span className="shot-inline-text-mirror" aria-hidden="true">{text || '在这里写下故事…'}{'\u200b'}</span>
            <textarea className="shot-inline-text-input" aria-label="正文" rows={1} value={text}
              disabled={busy} placeholder="在这里写下故事…" onChange={(event) => onTextChange(event.target.value)} />
          </> : text || '暂无正文'}
        </dd>
      </div>
    </dl> : <div className="workspace-state" role="status"><LoaderCircle size={16} className="spin" />正在加载剧本…</div>}
  </section>
}
