import { useMemo, useState } from 'react'
import { Check, Compass, Mountain, Search, Star } from 'lucide-react'
import ChapterAssetImage from './ChapterAssetImage'
import { CHAPTER_IMAGE_LIMITS } from './scriptChapterAssetImages'
import {
  ASSET_REFERENCE_ROLE_META,
  nextReferenceRole,
  resolveDefaultReferenceRole,
  type AssetReferenceRole,
  type AssetVisualReferenceItem,
  type ProjectReferenceVisualOption,
} from '@/types/worldVisualBible'
import {
  Dialog,
  DialogDescription,
  DialogTitle,
  DrawerContent,
} from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { cn } from '@/lib/utils'

interface ScriptAssetReferencePickerProps {
  assetId: number
  assetKind?: string
  assetName: string
  parentAssetId?: number | null
  currentVisualId?: number | null
  options: ProjectReferenceVisualOption[]
  selectedItems: AssetVisualReferenceItem[]
  onClose: () => void
  onConfirm: (selected: AssetVisualReferenceItem[]) => void
}

type ReferenceFilterTab = 'ALL' | 'CURRENT' | 'SCENE' | 'CHARACTER' | 'PROP'

const FILTER_TABS: ReadonlyArray<{ value: ReferenceFilterTab; label: string }> = [
  { value: 'ALL', label: '全部' },
  { value: 'CURRENT', label: '当前对象' },
  { value: 'SCENE', label: '场景' },
  { value: 'CHARACTER', label: '角色' },
  { value: 'PROP', label: '道具' },
]

interface PickerSection {
  id: string
  title: string
  subtitle?: string
  items: ProjectReferenceVisualOption[]
}

/** 跨资产分组参考图选择器：按项目画风锚点、母场景与关联场景、当前对象及同项目其他资产分组，并支持逐张切换参考角色。 */
export default function ScriptAssetReferencePicker({
  assetId,
  assetKind,
  assetName,
  parentAssetId,
  currentVisualId,
  options,
  selectedItems,
  onClose,
  onConfirm,
}: ScriptAssetReferencePickerProps) {
  const [selection, setSelection] = useState<AssetVisualReferenceItem[]>(() => [...selectedItems])
  const [filterTab, setFilterTab] = useState<ReferenceFilterTab>('ALL')
  const [query, setQuery] = useState('')

  const selectedMap = useMemo(
    () => new Map(selection.map((item) => [item.referenceVisualId, item.role])),
    [selection],
  )

  const candidates = useMemo(() => {
    const keyword = query.trim().toLowerCase()
    return options.filter((opt) => {
      if (currentVisualId != null && opt.visualId === currentVisualId) return false
      if (filterTab === 'CURRENT' && opt.assetId !== assetId) return false
      if (filterTab === 'SCENE' && opt.assetKind !== 'SCENE') return false
      if (filterTab === 'CHARACTER' && opt.assetKind !== 'CHARACTER') return false
      if (filterTab === 'PROP' && opt.assetKind !== 'PROP') return false
      if (keyword) {
        const hay = `${opt.assetName} ${opt.visualName}`.toLowerCase()
        if (!hay.includes(keyword)) return false
      }
      return true
    })
  }, [options, currentVisualId, filterTab, assetId, query])

  const sections = useMemo<PickerSection[]>(() => {
    const placed = new Set<number>()
    const result: PickerSection[] = []

    const anchorItems = candidates.filter((opt) => opt.projectStyleAnchor)
    if (anchorItems.length) {
      anchorItems.forEach((opt) => placed.add(opt.visualId))
      result.push({
        id: 'style-anchor',
        title: '项目画风锚点',
        subtitle: '从像素层面对齐全项目笔触、线条与色盘',
        items: anchorItems,
      })
    }

    const relatedSceneItems = candidates.filter((opt) => {
      if (placed.has(opt.visualId) || opt.assetKind !== 'SCENE' || opt.assetId === assetId) return false
      const isParent = parentAssetId != null && opt.assetId === parentAssetId
      const isSibling = parentAssetId != null && opt.parentAssetId === parentAssetId
      const isChild = opt.parentAssetId === assetId
      return isParent || isSibling || isChild
    })
    if (relatedSceneItems.length) {
      relatedSceneItems.forEach((opt) => placed.add(opt.visualId))
      result.push({
        id: 'related-scenes',
        title: '归属母场景与同区域场景',
        subtitle: '延续同一区域的建筑材质、植被与远景呼应',
        items: relatedSceneItems,
      })
    }

    const currentItems = candidates.filter((opt) => !placed.has(opt.visualId) && opt.assetId === assetId)
    if (currentItems.length) {
      currentItems.forEach((opt) => placed.add(opt.visualId))
      result.push({
        id: 'current-asset',
        title: `当前对象 · ${assetName}`,
        subtitle: '用于同一资产的多角度或状态一致性锁定',
        items: currentItems,
      })
    }

    const otherScenes = candidates.filter((opt) => !placed.has(opt.visualId) && opt.assetKind === 'SCENE')
    if (otherScenes.length) {
      otherScenes.forEach((opt) => placed.add(opt.visualId))
      result.push({
        id: 'other-scenes',
        title: '同项目其他场景',
        items: otherScenes,
      })
    }

    const otherCharacters = candidates.filter((opt) => !placed.has(opt.visualId) && opt.assetKind === 'CHARACTER')
    if (otherCharacters.length) {
      otherCharacters.forEach((opt) => placed.add(opt.visualId))
      result.push({
        id: 'other-characters',
        title: '同项目角色',
        items: otherCharacters,
      })
    }

    const otherProps = candidates.filter((opt) => !placed.has(opt.visualId) && opt.assetKind === 'PROP')
    if (otherProps.length) {
      otherProps.forEach((opt) => placed.add(opt.visualId))
      result.push({
        id: 'other-props',
        title: '同项目道具',
        items: otherProps,
      })
    }

    return result
  }, [candidates, assetId, assetName, parentAssetId])

  const toggle = (option: ProjectReferenceVisualOption) => {
    setSelection((previous) => {
      if (previous.some((item) => item.referenceVisualId === option.visualId)) {
        return previous.filter((item) => item.referenceVisualId !== option.visualId)
      }
      if (previous.length >= CHAPTER_IMAGE_LIMITS.references) {
        return previous
      }
      const role = resolveDefaultReferenceRole(assetId, assetKind, option)
      return [...previous, { referenceVisualId: option.visualId, role }]
    })
  }

  const cycleRole = (visualId: number) => {
    setSelection((previous) => previous.map((item) => (
      item.referenceVisualId === visualId
        ? { ...item, role: nextReferenceRole(item.role) }
        : item
    )))
  }

  return (
    <Dialog open onOpenChange={(open) => { if (!open) onClose() }}>
      <DrawerContent
        closeLabel="关闭参考图选择"
        overlayClassName="z-[130]"
        className="z-[135] max-w-[560px] gap-0 p-0"
      >
        <header className="shrink-0 space-y-2.5 border-b border-white/[0.08] px-5 py-3.5 pr-12">
          <div>
            <DialogTitle className="text-[15px] font-semibold text-zinc-50">选择参考图（支持跨资产联动）</DialogTitle>
            <DialogDescription className="mt-0.5 text-xs text-zinc-400">
              {assetName} · 选中后可点击角色标签切换「主体一致 / 画风锚点 / 场景联动」
            </DialogDescription>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <div className="inline-flex rounded-lg border border-white/[0.08] bg-[#0b0b0d] p-0.5">
              {FILTER_TABS.map((tab) => (
                <button
                  key={tab.value}
                  type="button"
                  onClick={() => setFilterTab(tab.value)}
                  className={cn(
                    'cursor-pointer rounded-md px-2 py-1 text-[11px] font-medium transition-colors',
                    filterTab === tab.value
                      ? 'bg-white text-zinc-950'
                      : 'text-zinc-400 hover:text-zinc-100',
                  )}
                >
                  {tab.label}
                </button>
              ))}
            </div>
            <div className="relative min-w-[140px] flex-1">
              <Search size={12} aria-hidden="true" className="pointer-events-none absolute left-2.5 top-1/2 -translate-y-1/2 text-zinc-500" />
              <Input
                aria-label="搜索参考图"
                value={query}
                placeholder="筛选资产或图片名…"
                onChange={(event) => setQuery(event.target.value)}
                className="h-7 border-white/[0.08] bg-[#0b0b0d] pl-7 text-xs placeholder:text-zinc-500"
              />
            </div>
          </div>
        </header>

        <div className="min-h-0 flex-1 space-y-5 overflow-y-auto px-5 py-4">
          {sections.length > 0 ? sections.map((section) => (
            <section key={section.id} className="space-y-2">
              <div className="flex flex-wrap items-baseline justify-between gap-2">
                <h3 className="inline-flex items-center gap-1.5 text-xs font-semibold text-zinc-200">
                  {section.id === 'style-anchor' && <Star size={12} className="text-amber-300" />}
                  {section.id === 'related-scenes' && <Compass size={12} className="text-emerald-300" />}
                  {section.id === 'other-scenes' && <Mountain size={12} className="text-zinc-400" />}
                  <span>{section.title}</span>
                </h3>
                {section.subtitle && <span className="text-[10.5px] text-zinc-500">{section.subtitle}</span>}
              </div>
              <div className="grid grid-cols-3 gap-2.5">
                {section.items.map((option) => {
                  const role: AssetReferenceRole | undefined = selectedMap.get(option.visualId)
                  const active = role != null
                  const disabled = !active && selection.length >= CHAPTER_IMAGE_LIMITS.references
                  const roleMeta = role ? ASSET_REFERENCE_ROLE_META[role] : null
                  return (
                    <div
                      key={option.visualId}
                      className={cn(
                        'flex flex-col gap-1.5 rounded-xl border p-1.5 transition-all',
                        active
                          ? 'border-white/55 bg-white/[0.08]'
                          : 'border-white/[0.08] bg-[#16161a] hover:border-white/[0.2]',
                        disabled && 'opacity-45',
                      )}
                    >
                      <button
                        type="button"
                        aria-pressed={active}
                        disabled={disabled}
                        onClick={() => toggle(option)}
                        className="flex cursor-pointer flex-col gap-1.5 text-left disabled:cursor-not-allowed"
                      >
                        <span className="relative grid aspect-[4/3] w-full place-items-center overflow-hidden rounded-lg bg-[#0d0d10]">
                          <ChapterAssetImage preview={{ src: option.previewUrl }} alt={`${option.assetName} · ${option.visualName}`} compact />
                          {option.projectStyleAnchor && (
                            <span className="absolute left-1 top-1 inline-flex items-center gap-0.5 rounded bg-amber-400/90 px-1 py-0.5 text-[9px] font-semibold text-zinc-950 shadow">
                              <Star size={8} className="fill-current" />
                              锚点
                            </span>
                          )}
                          {active && (
                            <span className="absolute right-1 top-1 inline-flex h-5 w-5 items-center justify-center rounded-full bg-white text-zinc-950 shadow">
                              <Check size={11} aria-hidden="true" />
                            </span>
                          )}
                        </span>
                        <span className="truncate text-[11px] font-medium text-zinc-100">{option.assetName}</span>
                        <span className="-mt-1 truncate text-[10px] text-zinc-400">{option.visualName}</span>
                      </button>
                      {active && roleMeta && (
                        <button
                          type="button"
                          title={`${roleMeta.hint}（点击切换参考角色）`}
                          onClick={() => cycleRole(option.visualId)}
                          className={cn(
                            'w-full cursor-pointer truncate rounded-md border px-1.5 py-0.5 text-center text-[10px] font-medium transition-opacity hover:opacity-90',
                            roleMeta.badgeClassName,
                          )}
                        >
                          {roleMeta.label} ↻
                        </button>
                      )}
                    </div>
                  )
                })}
              </div>
            </section>
          )) : (
            <p className="py-8 text-center text-xs text-zinc-500">当前项目暂无可选的已生成图片。</p>
          )}
        </div>

        <footer className="flex shrink-0 items-center justify-end gap-2 border-t border-white/[0.08] bg-[#111113] px-5 py-3.5">
          <small className="mr-auto text-xs text-zinc-400">
            已选 {selection.length}/{CHAPTER_IMAGE_LIMITS.references} 张
          </small>
          <Button variant="secondary" size="sm" onClick={onClose}>取消</Button>
          <Button size="sm" onClick={() => { onConfirm(selection); onClose() }}>确认选择</Button>
        </footer>
      </DrawerContent>
    </Dialog>
  )
}
