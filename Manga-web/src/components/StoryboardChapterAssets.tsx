import { useState } from 'react'
import ChapterAssetCatalog, { useChapterAssetCatalog } from './ChapterAssetCatalog'
import ScriptAssetDrawer from './ScriptAssetDrawer'
import { flattenChapterImageGroups } from './scriptChapterAssetImages'

interface StoryboardChapterAssetsProps {
  accessToken: string
  projectId: number | string
  chapterId: number | string
}

/** 在分镜侧栏查看本章资产和图片详情（只读态）。 */
export default function StoryboardChapterAssets({
  accessToken,
  projectId,
  chapterId,
}: StoryboardChapterAssetsProps) {
  const catalog = useChapterAssetCatalog(accessToken, projectId, chapterId)
  const [visualId, setVisualId] = useState<number | null>(null)
  const { asset, items } = catalog
  const group = visualId == null || !asset
    ? null
    : flattenChapterImageGroups(asset.groups).find((item) => item.images.some((image) => image.id === visualId))
  const image = group?.images.find((item) => item.id === visualId)

  return (
    <>
      <ChapterAssetCatalog
        catalog={catalog}
        onOpen={(_group, img) => { if (img) setVisualId(img.id) }}
      />
      {asset && group && image && (
        <ScriptAssetDrawer
          key={image.id}
          asset={asset}
          group={group}
          image={image}
          assets={items}
          accessToken={accessToken}
          projectId={projectId}
          chapterId={chapterId}
          onClose={() => setVisualId(null)}
          readOnly
        />
      )}
    </>
  )
}
