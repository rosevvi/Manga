import React from 'react'
import { createRoot } from 'react-dom/client'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { I18nextProvider } from 'react-i18next'
import i18n from '../../src/lib/i18n'
import CreativeRunDetails, { ConversationTurnHistory } from '../../src/components/CreativeRunDetails'
import { ConversationUserTurn } from '../../src/components/ConversationTurns'
import ConversationViewport from '../../src/components/ConversationViewport'
import MangaAssistant from '../../src/components/MangaAssistant'
import AiProviderSettings from '../../src/features/settings/AiProviderSettings'
import ProjectSettingsDialog from '../../src/components/ProjectSettingsDialog'
import ProjectWorkspace from '../../src/components/ProjectWorkspace'
import ScriptAssetDrawer from '../../src/components/ScriptAssetDrawer'
import AdminSystemConfig from '../../src/features/admin/AdminSystemConfig'
import { saveAssetVisual } from '../../src/api/projectAssetApi'
import { generateAssetImage } from '../../src/api/creativeRunApi'
import { WorkspaceConfirmProvider } from '../../src/components/WorkspaceConfirmDialog'
import { chapterAssetView } from '../../src/components/scriptChapterAssetImages'
import { CHAPTER_ASSET_CATEGORY } from '../../src/constants/project'
import { LanguageProvider } from '../../src/i18n/LanguageContext'
import '../../src/styles/globals.css'

/** Mount the production editors with a scoped project and either a draft or a saved visual. */
function ImagePromptPreview({ creating }) {
  const asset = chapterAssetView({ id: 11, assetKind: 'CHARACTER', fields: { displayName: '清虚道长' },
    variants: [
      { id: 31, stateName: '常态', description: '【题材风格】仙侠｜素雅道袍配一支白玉簪。\n【发型与发饰】灰发束冠。\n【服饰与配饰】青色长袍。', anchors: ['白玉簪'] },
      { id: 32, stateName: '蒙面态', description: '黑布遮面，外披灰斗篷。', anchors: ['青铜扣'] },
    ],
    visuals: [{ id: 21, visualKind: 'FRONT', displayName: '正面', prompt: '已有设定词',
      imageWidth: 1536, imageHeight: 1024, referenceVisualIds: [] },
    { id: 22, visualKind: 'SIDE', displayName: '侧面', previewUrl: '/fixture.png' }],
  }, CHAPTER_ASSET_CATEGORY.CHARACTER)
  return <LanguageProvider><WorkspaceConfirmProvider>
    <ScriptAssetDrawer asset={asset} group={asset.groups[0]} image={creating ? null : asset.groups[0].images[0]}
      assets={[asset]} accessToken="fixture-token" projectId={1}
      onSave={(assetId, visualId, payload) => saveAssetVisual('fixture-token', 1, assetId, visualId, payload)}
      onGenerate={id => generateAssetImage('fixture-token', 1, id)}
      modelOptions={[
        { configId: 12, provider: 'AGNES', name: '图像模型 A', model: 'a', sizes: ['1248x832'] },
        { configId: 13, provider: 'AGNES', name: '图像模型 B', model: 'b', sizes: ['1024x1024'],
          supportsReferences: true, referenceSizes: ['1536x1024'], maxReferenceImages: 1 },
        { configId: 14, provider: 'AGNES', name: '图像模型 C', model: 'c', sizes: ['1024x1024'],
          supportsReferences: true, referenceSizes: ['1536x1024'], maxReferenceImages: 3 },
      ]} />
    <MangaAssistant accessToken="fixture-token" userId={1} projectId={1} projects={[{ id: 1, name: '庭院故事' }]} />
  </WorkspaceConfirmProvider></LanguageProvider>
}

/** 只由隔离浏览器测试加载，所有 API 指向测试进程的假服务。 */
function Preview() {
  const params = new URLSearchParams(location.search)
  const runId = params.get('run') || 'stream-run'
  const view = params.get('view')
  const [stage, setStage] = React.useState(params.has('overview') ? 'OVERVIEW' : 'SCRIPT')
  const [chapter, setChapter] = React.useState(null)
  if (view === 'ai-settings') return <LanguageProvider><WorkspaceConfirmProvider>
    <AiProviderSettings accessToken="fixture-token" />
  </WorkspaceConfirmProvider></LanguageProvider>
  if (view === 'project-settings') return <LanguageProvider>
    <ProjectSettingsDialog open accessToken="fixture-token" onOpenChange={() => {}} />
  </LanguageProvider>
  if (view === 'image-prompt') return <ImagePromptPreview creating={params.has('create')} />
  if (view === 'system-config') return <LanguageProvider><WorkspaceConfirmProvider>
    <AdminSystemConfig accessToken="fixture-token" />
  </WorkspaceConfirmProvider></LanguageProvider>
  if (view === 'script-chapter') return <LanguageProvider><WorkspaceConfirmProvider>
    <ProjectWorkspace accessToken="fixture-token" projectId={1} initialStage={stage} storyboardChapterId={chapter}
      onNavigateStage={(next, search) => {
        setChapter(Number(new URLSearchParams(search).get('chapter')))
        setStage(next)
      }} />
  </WorkspaceConfirmProvider></LanguageProvider>
  if (view === 'project-task') return <MangaAssistant accessToken="fixture-token" userId={1} projectId={Number(params.get('project') ?? 1)}
    projects={[{ id: 1, name: '庭院故事' }, { id: 2, name: '海上明月' }]} />
  const conversation = view === 'conversation' || view === 'history'
  return <div className="task-center flex flex-col bg-[#09090b]" style={{ position: 'relative', width: '100%', height: '100vh', inset: 'auto', borderRadius: 0 }}>
    <ConversationViewport enabled={conversation} conversationKey={runId}>
      {view === 'history' ? <>
        <ConversationUserTurn text="请继续完善这段剧本。" />
        <ConversationUserTurn text={Array.from({ length: 18 }, (_, index) => `第 ${index + 1} 行创作要求，请保持角色行为与这段剧情一致。`).join('\n')} />
        <ConversationTurnHistory accessToken="fixture-token" runId={runId} answer="已提交回答。" />
      </>
        : <CreativeRunDetails accessToken="fixture-token" runId={runId} conversationView={conversation} taskView={!conversation} />}
    </ConversationViewport>
  </div>
}

const fixtureQueryClient = new QueryClient({
  defaultOptions: { queries: { retry: false } },
})

createRoot(document.getElementById('root')).render(
  <I18nextProvider i18n={i18n}>
    <QueryClientProvider client={fixtureQueryClient}>
      <Preview />
    </QueryClientProvider>
  </I18nextProvider>,
)
