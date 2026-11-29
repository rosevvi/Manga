import { useState } from 'react'
import ChapterAssetCatalog, { useChapterAssetCatalog } from './ChapterAssetCatalog'
import ScriptAssetDrawer from './ScriptAssetDrawer'
import { flattenChapterImageGroups } from './scriptChapterAssetImages'

/** 在分镜侧栏查看本章资产和图片详情。 */
export default function StoryboardChapterAssets({ accessToken, projectId, chapterId }) {
  const catalog = useChapterAssetCatalog(accessToken, projectId, chapterId)
  const [visualId, setVisualId] = useState(null)
  const { asset, items } = catalog
  const group = visualId == null || !asset ? null : flattenChapterImageGroups(asset.groups)
    .find((item) => item.images.some((image) => image.id === visualId))
  const image = group?.images.find((item) => item.id === visualId)

  return <>
    <ChapterAssetCatalog catalog={catalog} onOpen={(_group, image) => setVisualId(image.id)} />
    {image && <ScriptAssetDrawer key={image.id} asset={asset} group={group}
      image={image} assets={items} onClose={() => setVisualId(null)} readOnly />}
  </>
}
