import React from 'react'
import { createRoot } from 'react-dom/client'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { I18nextProvider } from 'react-i18next'
import i18n from '../../src/lib/i18n'
import CreativeRunDetails, { ConversationTurnHistory } from '../../src/components/CreativeRunDetails'
import { ConversationUserTurn } from '../../src/components/ConversationTurns'
import ConversationViewport from '../../src/components/ConversationViewport'
import MangaAssistant from '../../src/components/MangaAssistant'
import ProjectWorkspace from '../../src/components/ProjectWorkspace'
import ScriptAssetDrawer from '../../src/components/ScriptAssetDrawer'
import StoryboardModule from '../../src/components/StoryboardModule'
import { WorkspaceConfirmProvider } from '../../src/components/WorkspaceConfirmDialog'
import { chapterAssetView } from '../../src/components/scriptChapterAssetImages'
import { CHAPTER_ASSET_CATEGORY } from '../../src/constants/project'
import { LanguageProvider } from '../../src/i18n/LanguageContext'
import '../../src/styles/globals.css'

/** Mount the production editors with a scoped project and a saved visual or shot. */
function PromptDraftPreview({ image }) {
  const asset = chapterAssetView({ id: 11, fields: { displayName: '清虚道长' },
    visuals: [{ id: 21, visualKind: 'FRONT', displayName: '正面', prompt: '已有设定词',
      imageWidth: 1536, imageHeight: 1024, referenceVisualIds: [22] },
    { id: 22, visualKind: 'SIDE', displayName: '侧面', previewUrl: '/fixture.png' }],
  }, CHAPTER_ASSET_CATEGORY.CHARACTER)
  return <LanguageProvider><WorkspaceConfirmProvider>
    {image ? <ScriptAssetDrawer asset={asset} group={asset.groups[0]} image={asset.groups[0].images[0]}
      assets={[asset]} modelOptions={[]} accessToken="fixture-token" projectId={1} chapterId={5} />
      : <StoryboardModule accessToken="fixture-token" projectId={1} stage="STORYBOARD" />}
    <MangaAssistant accessToken="fixture-token" userId={1} projectId={1} projects={[{ id: 1, name: '庭院故事' }]} />
  </WorkspaceConfirmProvider></LanguageProvider>
}

/** 只由隔离浏览器测试加载，所有 API 指向测试进程的假服务。 */
function Preview() {
  const params = new URLSearchParams(location.search)
  const runId = params.get('run') || 'stream-run'
  const view = params.get('view')
  if (view === 'image-prompt-draft' || view === 'shot-prompt-draft') return <PromptDraftPreview image={view === 'image-prompt-draft'} />
  if (view === 'script-chapter') return <LanguageProvider><WorkspaceConfirmProvider>
    <ProjectWorkspace accessToken="fixture-token" projectId={1} initialStage="SCRIPT" />
  </WorkspaceConfirmProvider></LanguageProvider>
  if (view === 'project-task') return <MangaAssistant accessToken="fixture-token" userId={1} projectId={1}
    projects={[{ id: 1, name: '庭院故事' }]} />
  const conversation = view === 'conversation' || view === 'history'
  return <div className="task-center flex flex-col bg-[#09090b]" style={{ position: 'relative', width: '100%', height: '100vh', inset: 'auto', borderRadius: 0 }}>
    <ConversationViewport enabled={conversation} conversationKey={runId}>
      {view === 'history' ? <>
        <ConversationUserTurn text="请继续完善这段剧本。" />
        <ConversationUserTurn text={Array.from({ length: 18 }, (_, index) => `第 ${index + 1} 行创作要求，请保持角色行为与这段剧情一致。`).join('\n')} />
        <ConversationTurnHistory accessToken="fixture-token" runId={runId} answer="已提交回答。" />
      </>
        : <CreativeRunDetails accessToken="fixture-token" runId={runId} conversationView={conversation} />}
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
