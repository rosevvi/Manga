import { useEffect, useState } from 'react'
import { BookOpen, FileText, Plus } from 'lucide-react'
import { createManualRun } from '../api/creativeRunApi'
import { createProjectAsset, listProjectAssets, saveAssetVisual, setAssetPrimaryVisual,
  setChapterAsset, updateProjectAsset } from '../api/projectAssetApi'
import { listImageGenerationOptions } from '../api/generationApi'
import { CREATIVE_OPERATION, CREATIVE_PERMISSION, CREATIVE_RESOURCE } from '../constants/creative'
import { useLanguage } from '../i18n/LanguageContext'
import ChapterAssetCatalog, { CHAPTER_ASSET_CATEGORIES, useChapterAssetCatalog } from './ChapterAssetCatalog'
import ChapterAssetImage from './ChapterAssetImage'
import ChapterAssetExtractionStatus from './ChapterAssetExtractionStatus'
import ChapterAssetEditor from './ChapterAssetEditor'
import { openCreativeTask } from './creativeTaskEvents'
import ScriptAssetDrawer from './ScriptAssetDrawer'
import { flattenChapterImageGroups } from './scriptChapterAssetImages'
import './script-chapter-workspace.css'

/** 章节概要与资产工作区共享当前选中的对象，图片详情按需从右侧展开。 */
export default function ScriptChapterWorkspace({ chapter, project, projectId, accessToken, sourcePanel, onOpenSource, onShowAssets }) {
  const { locale } = useLanguage()
  const [detail, setDetail] = useState(null)
  const [editor, setEditor] = useState(null)
  const [modelOptions, setModelOptions] = useState([])
  const [modelError, setModelError] = useState('')
  const catalog = useChapterAssetCatalog(accessToken, projectId, chapter.id)
  const { category, assets, items, asset, select, refresh, setError } = catalog
  const detailAsset = detail && items.find((item) => item.id === detail.assetId)
  const detailGroup = detailAsset && flattenChapterImageGroups(detailAsset.groups).find((item) => item.id === detail.groupId)
  const detailImage = detailGroup?.images.find((item) => item.id === detail.imageId)
  const coverUrl = project?.coverPreviewUrl || project?.coverUrl
  const synopsis = chapter.synopsis?.trim()
  const updated = Date.parse(chapter.updatedAt)

  useEffect(() => {
    if (!detail) return undefined
    let active = true
    listImageGenerationOptions(accessToken).then((result) => {
      if (active) { setModelOptions(result); setModelError('') }
    }).catch((failure) => { if (active) setModelError(failure.message) })
    return () => { active = false }
  }, [accessToken, detail])

  const chooseAsset = (value, assetId) => {
    select(value, assetId)
    onShowAssets()
  }
  const openImage = (group, image) => setDetail({ assetId: asset.id, groupId: group.id, imageId: image?.id })
  const saveAsset = async (fields) => {
    let id = editor.asset?.id
    if (id) await updateProjectAsset(accessToken, projectId, id, fields)
    else ({ id } = await createProjectAsset(accessToken, projectId, {
      fields, assetKind: editor.category.kind, chapterId: chapter.id,
    }))
    await refresh()
    chooseAsset(editor.category.value, id)
  }
  const linkAsset = async (id, attached) => {
    await setChapterAsset(accessToken, projectId, chapter.id, id, attached)
    await refresh()
    if (attached) chooseAsset(editor.category.value, id)
  }
  const availableAssets = async () => (await listProjectAssets(accessToken, projectId)).filter((item) =>
    item.assetKind === editor.category.kind && !assets[editor.category.value].some((linked) => linked.id === item.id))
    .map((item) => ({ value: item.id, label: item.displayName }))
  const startGeneration = (visualId) => createManualRun(accessToken, {
    requestId: globalThis.crypto.randomUUID(), projectId, operationType: CREATIVE_OPERATION.GENERATE_ASSET_IMAGE,
    target: { resourceType: CREATIVE_RESOURCE.ASSET_VISUAL, resourceId: visualId },
    permissionPolicy: CREATIVE_PERMISSION.PROPOSE_CHANGES, instruction: '生成资产图片',
  })
  const updatePrimary = async (assetId, visualId) => {
    await setAssetPrimaryVisual(accessToken, projectId, assetId, visualId)
    await refresh()
  }

  return <>
    {sourcePanel || <section className="project-content-panel chapter-overview" aria-label="章节概览">
      <header className="chapter-overview-header">
        <div className="chapter-overview-title">
          <h2>{chapter.title}</h2>
          {Number.isFinite(updated) && <time dateTime={chapter.updatedAt}>
            更新于 {new Date(updated).toLocaleString(locale, { dateStyle: 'short', timeStyle: 'short' })}
          </time>}
        </div>
        <button type="button" className="workspace-secondary" onClick={onOpenSource}><FileText size={15} aria-hidden="true" />查看原文</button>
      </header>

      <ChapterAssetExtractionStatus accessToken={accessToken} projectId={projectId} chapterId={chapter.id} onComplete={refresh} />
      <section className="chapter-card chapter-summary">
        <h3 className="chapter-card-title"><BookOpen size={16} aria-hidden="true" />章节概要</h3>
        <div className="chapter-summary-body">
          <div className="chapter-image-frame"><ChapterAssetImage preview={coverUrl ? { src: coverUrl } : null} alt="项目封面" /></div>
          <dl>
            <div><dt>章节名称</dt><dd>{chapter.title}</dd></div>
            <div><dt>章节摘要</dt><dd>{synopsis || '暂无章节摘要'}</dd></div>
          </dl>
        </div>
      </section>

      <div className="chapter-overview-grid">
        {CHAPTER_ASSET_CATEGORIES.map((item) => <OverviewAssetList key={item.value} category={item}
          items={assets[item.value]} onSelect={chooseAsset} onAdd={() => setEditor({ category: item })} />)}
      </div>
    </section>}

    <aside className="chapter-assets-panel" aria-label="章节资产">
      <ChapterAssetCatalog catalog={catalog} onOpen={openImage} onAddImage={openImage}>
        <div className="chapter-asset-toolbar">
          <button type="button" className="workspace-secondary" onClick={() => setEditor({ category })}><Plus size={15} />添加{category.label}</button>
          {asset && <button type="button" className="workspace-secondary" onClick={() => setEditor({ category, asset })}>编辑资料</button>}
          {asset && <button type="button" className="workspace-secondary" onClick={() => void linkAsset(asset.id, false)
            .catch((failure) => setError(failure.message))}>移出本章</button>}
        </div>
      </ChapterAssetCatalog>
    </aside>
    {detailGroup && <ScriptAssetDrawer key={detail.imageId || detail.groupId} asset={detailAsset} group={detailGroup}
      image={detailImage} assets={items} modelOptions={modelOptions} modelError={modelError}
      accessToken={accessToken} projectId={projectId} chapterId={chapter.id}
      onSave={(assetId, visualId, payload) => saveAssetVisual(accessToken, projectId, assetId, visualId, payload)}
      onBaseline={updatePrimary} onGenerate={startGeneration}
      onClose={(savedAssetId, run) => {
        setDetail(null)
        if (savedAssetId) { chooseAsset(category.value, savedAssetId); void refresh() }
        if (run) openCreativeTask(run.runId, projectId)
      }} />}
    {editor && <ChapterAssetEditor {...editor} loadAvailable={availableAssets} onSave={saveAsset}
      onAttach={(id) => linkAsset(id, true)} onClose={() => setEditor(null)} />}
  </>
}

/** 概览缩略图定位右侧资产面板。 */
function OverviewAssetList({ category, items, onSelect, onAdd }) {
  const Icon = category.icon
  return <section className="chapter-card">
    <h3 className="chapter-card-title"><Icon size={16} aria-hidden="true" />{category.overviewTitle}<small>{items.length}</small>
      <button type="button" className="workbench-icon-button chapter-overview-add" aria-label={`添加${category.label}`} onClick={onAdd}><Plus size={14} /></button></h3>
    {items.length ? <div className="chapter-overview-assets" data-category={category.value}>
      {items.map((item) => <button type="button" key={item.id} className="chapter-image-button"
        aria-label={`查看${category.label} ${item.name}`} onClick={() => onSelect(category.value, item.id)}>
        <span className="chapter-image-frame"><ChapterAssetImage preview={item.preview} /></span>
        <strong>{item.name}</strong>
        {item.role && <small>{item.role}</small>}
      </button>)}
    </div> : <p className="chapter-panel-note">暂无{category.label}</p>}
  </section>
}
