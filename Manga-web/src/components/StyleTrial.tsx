import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { generateAssetImage } from '@/api/creativeRunApi'
import { listImageGenerationOptions } from '@/api/generationApi'
import { saveAssetVisual, setAssetPrimaryVisual } from '@/api/projectAssetApi'
import type { StyleEdition, StyleSlot } from '@/api/studioApi'
import { getErrorMessage } from '@/lib/errors'
import { toast } from '@/stores/toastStore'
import type { ProjectOverviewAssetItem } from '@/types/project'
import { CHAPTER_ASSET_CATEGORIES, useChapterAssetCatalog } from './ChapterAssetCatalog'
import ScriptAssetDrawer from './ScriptAssetDrawer'
import { flattenChapterImageGroups } from './scriptChapterAssetImages'
import { styleSlots } from './imageStyle'
import WorkspaceSelect from './WorkspaceSelect'
import { Button } from './ui/button'

const trialKinds: Record<StyleSlot, string> = {
  CHARACTER: 'FRONT', SCENE: 'SCENE_DESIGN', PROP: 'PROP_DESIGN', FUSION: 'CONTEXT',
}

interface Props {
  token: string
  project: number | string
  ratio?: string | null
  slot: StyleSlot
  samples: StyleEdition['samples']
  assets: ProjectOverviewAssetItem[]
  refresh: () => void
}

export default function StyleTrial(props: Props) {
  const { slot, assets } = props
  const [id, setId] = useState<number>()
  const targets = assets.filter(a => a.assetKind === (slot === 'FUSION' ? 'CHARACTER' : slot) && a.firstChapterId)
  const target = targets.find(a => a.id === id) ?? targets[0]
  if (!target) return <p className="text-xs text-zinc-400">请先在章节中添加{slot === 'FUSION' ? '角色' : styleSlots[slot]}资产。</p>
  return <div className="space-y-2">
    <WorkspaceSelect label="试制对象" value={target.id} onChange={setId}
      options={targets.map(a => ({ value: a.id, label: a.displayName, description: a.firstChapterTitle ?? undefined }))} />
    <TrialImages key={target.id} {...props} target={target} />
  </div>
}

function TrialImages({ token, project, ratio, slot, target, refresh, samples }: Props & { target: ProjectOverviewAssetItem }) {
  const chapter = target.firstChapterId!
  const catalog = useChapterAssetCatalog(token, project, chapter)
  const [editing, setEditing] = useState<number>()
  const models = useQuery({ queryKey: ['trial-models', project], queryFn: () => listImageGenerationOptions(token),
    enabled: editing !== undefined })
  const category = CHAPTER_ASSET_CATEGORIES.find(c => c.kind === target.assetKind)!
  const asset = catalog.assets[category.value].find(a => a.id === target.id)
  const kind = trialKinds[slot]
  const group = asset && flattenChapterImageGroups(asset.groups).find(g => g.types.some(t => t.value === kind))
  if (!asset || !group) return <p>{catalog.error || (catalog.ready ? '未找到章节资产' : '正在读取资产…')}</p>
  const image = group.images.find(i => i.id === editing)
  return <>
    <div className="flex flex-wrap gap-1.5">
      <Button size="sm" type="button" variant="secondary" className="h-7 text-xs" onClick={() => setEditing(0)}>新建试制图</Button>
      {group.images.filter(i => i.visualKind === kind).map(i =>
        <Button type="button" key={i.id} size="sm" className="h-7 max-w-full text-xs" variant="ghost" onClick={() => setEditing(i.id)}>
          <span className="truncate">{i.label} · {i.busy ? '生成中' : '查看版本'}</span>
        </Button>)}
    </div>
    {editing !== undefined && <ScriptAssetDrawer asset={asset} assets={[asset]} group={group} image={image}
      trialSamples={slot === 'FUSION' ? samples : undefined}
      initialVisualKind={kind} initialLabel={styleSlots[slot] + '试制图 ' + (group.images.length + 1)}
      accessToken={token} projectId={project} chapterId={chapter} projectAspectRatio={ratio}
      modelOptions={models.data} modelError={models.error ? getErrorMessage(models.error) : ''}
      onSave={(assetId, visualId, payload) => saveAssetVisual(token, project, assetId, visualId, payload)}
      onBaseline={async (owner, visual) => {
        await setAssetPrimaryVisual(token, project, owner, visual)
        await catalog.refresh()
      }}
      onGenerate={id => generateAssetImage(token, project, id)}
      onClose={(_, run) => {
        setEditing(undefined)
        void catalog.refresh()
        refresh()
        if (run) toast.success('已提交试制任务，完成后点「查看版本」选择候选图')
      }} />}
  </>
}
