import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { resolveMediaUrl } from '@/api/mediaUrl'
import { listProjectReferenceVisuals } from '@/api/projectAssetApi'
import { queryKeys } from '@/lib/queryClient'
import {
  WORLD_VISUAL_BIBLE_SECTION_MAX_LENGTH,
  type AssetArtGuide,
  type ProjectReferenceVisualOption,
  type WorldVisualBible,
} from '@/types/worldVisualBible'
import WorkspaceSelect from './WorkspaceSelect'
import { Button } from './ui/button'
import { Textarea } from './ui/textarea'

const categories = [
  { kind: 'CHARACTER', name: '角色', example: '保留清晰的五官轮廓，衣料用柔和色块与少量褶皱表现。' },
  { kind: 'SCENE', name: '场景', example: '用远近雾色拉开树林层次，水面保留倒影和细碎波纹，弱化叶片勾线。' },
  { kind: 'PROP', name: '道具', example: '强调材质和使用痕迹，青铜有暗哑反光、边缘磨损与细微铜锈。' },
] as const

interface Props {
  accessToken: string
  projectId: string | number
  value: WorldVisualBible['guides']
  disabled: boolean
  onChange: (guides: WorldVisualBible['guides']) => void
}

export default function AssetArtGuides({ accessToken, projectId, value, disabled, onChange }: Props) {
  const [kind, setKind] = useState<ProjectReferenceVisualOption['assetKind']>('CHARACTER')
  const visuals = useQuery({
    queryKey: queryKeys.projects.referenceVisuals(projectId),
    queryFn: () => listProjectReferenceVisuals(accessToken, projectId),
    staleTime: 0,
  })
  const guide = value?.[kind]
  const category = categories.find(item => item.kind === kind)!
  const options = visuals.data ?? []
  const selected = options.find(option => option.visualId === guide?.visualId)
  const patch = (change: AssetArtGuide) => onChange({ ...value, [kind]: { ...guide, ...change } })

  return (
    <div className="space-y-3 rounded-xl border border-white/10 bg-white/[.025] p-3">
      <div className="flex items-center justify-between gap-2">
        <h3 className="text-xs font-medium text-zinc-200">分类画法</h3>
        <div className="flex gap-1 rounded-lg bg-black/30 p-1">
          {categories.map(item => (
            <Button key={item.kind} type="button" variant={kind === item.kind ? 'secondary' : 'ghost'}
              className="h-7 px-3 text-xs" aria-pressed={kind === item.kind} onClick={() => setKind(item.kind)}>
              {item.name}
            </Button>
          ))}
        </div>
      </div>
      <p className="text-[11px] leading-relaxed text-zinc-400">沿用项目核心画风，补充{category.name}的细节取舍、材质与光影。仅用于 AI 起草。</p>
      <Textarea key={kind} value={guide?.instruction ?? ''} disabled={disabled}
        className="min-h-20 resize-y text-xs leading-relaxed" aria-label={category.name + '画法'}
        placeholder={'例如，' + category.example} maxLength={WORLD_VISUAL_BIBLE_SECTION_MAX_LENGTH}
        onChange={event => patch({ instruction: event.target.value })} />
      <div className="flex items-center gap-2">
        {selected && <img className="size-11 shrink-0 rounded-md bg-black object-contain"
          src={resolveMediaUrl(selected.previewUrl)} alt={selected.visualName} />}
        <WorkspaceSelect<number | ''> label={category.name + '画风参考图'} className="min-w-0 flex-1"
          disabled={disabled || visuals.isPending} value={guide?.visualId ?? ''}
          placeholder={visuals.isPending ? '正在加载参考图' : '原参考图已不可用，请重新选择'}
          options={[
            { value: '', label: '不指定分类参考图' },
            ...options.map(item => ({ value: item.visualId, label: item.assetName + ' · ' + item.visualName })),
          ]}
          onChange={visualId => patch({ visualId: visualId || null })} />
      </div>
      <p className="text-[11px] leading-relaxed text-zinc-400">
        {visuals.isError ? '参考图加载失败，请稍后重试。' : '分类画法优先于公共规范。参考图仅在生图时推荐，选用后才会发送。'}
      </p>
    </div>
  )
}
