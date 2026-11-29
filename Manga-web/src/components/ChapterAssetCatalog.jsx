import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Box, ChevronDown, Image as ImageIcon, Mountain, Plus, Star, UserRound, UsersRound } from 'lucide-react'
import { listChapterAssets } from '../api/projectAssetApi'
import { CHAPTER_ASSET_CATEGORY } from '../constants/project'
import ChapterAssetImage from './ChapterAssetImage'
import { CREATIVE_PROJECT_CHANGED } from './creativeProjectEvents'
import { chapterAssetView, flattenChapterImageGroups } from './scriptChapterAssetImages'
import WorkspaceSelect from './WorkspaceSelect'
import './script-chapter-workspace.css'

const ASSET_REFRESH_INTERVAL_MS = 3000
const { CHARACTER, SCENE, PROP } = CHAPTER_ASSET_CATEGORY
export const CHAPTER_ASSET_CATEGORIES = Object.freeze([
  { value: CHARACTER, kind: 'CHARACTER', label: '角色', overviewTitle: '主要角色', icon: UsersRound },
  { value: SCENE, kind: 'SCENE', label: '场景', overviewTitle: '场景', icon: Mountain },
  { value: PROP, kind: 'PROP', label: '道具', overviewTitle: '道具', icon: Box },
])

/** 剧本和分镜共用章节资产的读取、选择和待生成图片刷新。 */
export function useChapterAssetCatalog(accessToken, projectId, chapterId) {
  const [selection, setSelection] = useState({ category: CHARACTER, assetId: null })
  const [chapterAssets, setChapterAssets] = useState(null)
  const [error, setError] = useState('')
  const request = useRef(0)
  const category = CHAPTER_ASSET_CATEGORIES.find((item) => item.value === selection.category)
  const assets = useMemo(() => Object.fromEntries(CHAPTER_ASSET_CATEGORIES.map(({ value, kind }) => [
    value, (chapterAssets || []).filter((item) => item.assetKind === kind).map((item) => chapterAssetView(item, value)),
  ])), [chapterAssets])
  const items = assets[category.value]
  const asset = items.find((item) => item.id === selection.assetId) || items[0]
  const hasPending = chapterAssets?.some((item) => item.visuals.some((visual) => visual.busy))
  const select = (value, assetId = null) => setSelection({ category: value, assetId })
  const refresh = useCallback(async () => {
    const stamp = ++request.current
    try {
      const result = await listChapterAssets(accessToken, projectId, chapterId)
      if (stamp === request.current) { setChapterAssets(result); setError('') }
    } catch (failure) {
      if (stamp === request.current) setError(failure.message)
    }
  }, [accessToken, projectId, chapterId])

  useEffect(() => {
    void refresh()
    const onProjectChange = (event) => { if (String(event.detail?.projectId) === String(projectId)) void refresh() }
    window.addEventListener(CREATIVE_PROJECT_CHANGED, onProjectChange)
    return () => { request.current += 1; window.removeEventListener(CREATIVE_PROJECT_CHANGED, onProjectChange) }
  }, [projectId, refresh])

  useEffect(() => {
    if (!hasPending) return undefined
    let stopped = false
    let timer
    const poll = async () => {
      await refresh()
      if (!stopped) timer = window.setTimeout(poll, ASSET_REFRESH_INTERVAL_MS)
    }
    timer = window.setTimeout(poll, ASSET_REFRESH_INTERVAL_MS)
    return () => { stopped = true; window.clearTimeout(timer) }
  }, [hasPending, refresh])

  return { category, assets, items, asset, select, refresh, ready: chapterAssets !== null, error, setError }
}

/** 统一的章节资产展示，剧本可以传入管理操作和添加图片入口。 */
export default function ChapterAssetCatalog({ catalog, onOpen, onAddImage, children }) {
  const { category, asset, items, select, ready, error, refresh } = catalog
  return <>
    <header className="chapter-assets-header">
      <div className="workbench-tabs chapter-assets-tabs" role="group" aria-label="资产类别">
        {CHAPTER_ASSET_CATEGORIES.map(({ value, label }) => <button type="button" key={value}
          className={value === category.value ? 'active' : ''} aria-pressed={value === category.value}
          onClick={() => select(value)}>{label}</button>)}
      </div>
      {asset && <WorkspaceSelect label={`当前${category.label}`} value={asset.id}
        options={items.map((item) => ({ value: item.id, label: item.name }))}
        onChange={(assetId) => select(category.value, assetId)} />}
    </header>
    {children}
    {error && <p className="workspace-alert" role="alert">{error} <button type="button" className="workspace-secondary" onClick={refresh}>重新读取</button></p>}
    {asset ? <>
      <AssetInformation category={category} asset={asset} onOpen={onOpen} />
      {asset.groups.map((group) => <AssetImageGroup key={`${asset.id}-${group.id}`} group={group}
        baselineImageId={asset.primaryVisualId} onOpen={onOpen} onAdd={onAddImage} />)}
    </> : !error && <p className="chapter-panel-note">{ready ? `暂无${category.label}资产` : '正在读取章节资产…'}</p>}
  </>
}

/** 展示资产属性并允许从封面打开首张详情图。 */
function AssetInformation({ category, asset, onOpen }) {
  const Icon = category.value === CHARACTER ? UserRound : category.icon
  const groups = flattenChapterImageGroups(asset.groups)
  const coverGroup = groups.find((group) => group.images.some((image) => image.id === asset.primaryVisualId))
    || groups.find((group) => group.images.some((image) => image.preview))
  const cover = coverGroup?.images.find((image) => image.id === asset.primaryVisualId)
    || coverGroup?.images.find((image) => image.preview)
  return <section className="chapter-card chapter-asset-info">
    <h3 className="chapter-card-title"><Icon size={16} aria-hidden="true" />{category.label}信息</h3>
    <div className="chapter-asset-info-body">
      {cover ? <button type="button" className="chapter-image-frame chapter-image-trigger"
        aria-label={`查看图片 ${asset.name}`} onClick={() => onOpen(coverGroup, cover)}>
        <ChapterAssetImage preview={cover.preview} />
      </button> : <div className="chapter-image-frame"><ChapterAssetImage preview={asset.preview} /></div>}
      <dl>
        <div><dt>名称</dt><dd>{asset.name}</dd></div>
        {asset.details.map(([key, value]) => <div key={key}><dt>{key}</dt><dd>{value}</dd></div>)}
        {asset.role && <div><dt>角色定位</dt><dd><span className="chapter-role-tag">{asset.role}</span></dd></div>}
      </dl>
    </div>
  </section>
}

/** 三视图随设定图分组，表情集使用独立的同级分组。 */
function AssetImageGroup({ group, baselineImageId, onOpen, onAdd, nested = false }) {
  const gallery = group.images.length || onAdd ? <div className="chapter-asset-gallery">
    {group.images.map((image) => <button type="button" className="chapter-image-button" key={image.id}
      aria-label={`查看图片 ${image.label}`} aria-haspopup="dialog" onClick={() => onOpen(group, image)}>
      <span className="chapter-image-frame" data-baseline={baselineImageId === image.id || undefined}>
        <ChapterAssetImage preview={image.preview} />
        {baselineImageId === image.id && <span className="chapter-image-baseline" title="基准图"><Star size={11} aria-hidden="true" /></span>}
      </span>
      <span>{image.label}</span>
      {image.busy ? <small>生成任务处理中</small> : !image.preview && <small>待生成</small>}
    </button>)}
    {onAdd && <button type="button" className="chapter-add-image" aria-label={`${group.title} 添加生成`}
      aria-haspopup="dialog" onClick={() => onAdd(group)}>
      <Plus size={20} aria-hidden="true" />添加生成
    </button>}
  </div> : <p className="chapter-panel-note">暂无图片</p>

  if (nested) return <section className="chapter-asset-subgroup">
    <h4>{group.title}</h4>{gallery}
  </section>

  return <details className="chapter-card chapter-asset-group" open>
    <summary className="chapter-card-title"><ImageIcon size={16} aria-hidden="true" />{group.title}
      <small>{group.images.length}</small><ChevronDown className="chapter-group-chevron" size={15} aria-hidden="true" />
    </summary>
    {gallery}
    {group.sections?.map((section) => <AssetImageGroup key={section.id} group={section}
      baselineImageId={baselineImageId} onOpen={onOpen} onAdd={onAdd} nested />)}
  </details>
}
