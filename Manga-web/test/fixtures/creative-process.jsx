import React from 'react'
import { createRoot } from 'react-dom/client'
import CreativeRunDetails, { ConversationTurnHistory } from '../../src/components/CreativeRunDetails'
import { ConversationUserTurn } from '../../src/components/ConversationTurns'
import ConversationViewport from '../../src/components/ConversationViewport'
import '../../src/styles.css'
import '../../src/components/creative-workbench.css'

/** 只由隔离浏览器测试加载，所有 API 指向测试进程的假服务。 */
function Preview() {
  const params = new URLSearchParams(location.search)
  const runId = params.get('run') || 'stream-run'
  const view = params.get('view')
  const conversation = view === 'conversation' || view === 'history'
  return <div className="task-center" style={{ position: 'relative', width: '100%', height: '100vh', inset: 'auto', borderRadius: 0 }}>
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

createRoot(document.getElementById('root')).render(<Preview />)
