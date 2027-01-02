import assert from 'node:assert/strict'
import http from 'node:http'
import { mkdir } from 'node:fs/promises'
import { resolve } from 'node:path'
import { createServer } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import { chromium } from 'playwright-core'
import { boardResponse, checkStoryboard } from './storyboard.browser.mjs'

/** 真浏览器使用生产组件和真实 SSE 分段，仅替换本机测试 API，不读取用户登录状态。 */
const output = resolve('node_modules/.cache/creative-process-browser')
await mkdir(output, { recursive: true })
const observed = { start: 0, renderCount: 0 }
const at = new Date(Date.now() - new Date().getTimezoneOffset() * 60_000).toISOString().slice(0, -1)
const baseItem = { runId: 'stream-run', stepId: 'root', ownerEpoch: 1,
  agentName: '项目管理助手', agentVersion: 1, occurredAt: at, resourceLinks: [] }
const longResult = ['章节正文已读取', ...Array.from({ length: 36 }, (_, index) => `第 ${index + 1} 段摘要`)].join('\n\n')
const trace = [
  [0, { type: 'STEP_STARTED', actionName: 'STEP_STARTED', status: 'RUNNING' }],
  [150, { type: 'CONTENT_DELTA', resultSummary: '正在读取章节并整理场景。' }],
  [350, { type: 'REASONING_DELTA', resultSummary: '供应商返回的分析摘要。' }],
  [1400, { type: 'TOOL_STARTED', actionName: 'get_chapter_content', actionId: 'read-1', actionLabel: '读取章节「初入」', status: 'RUNNING' }],
  [1750, { type: 'TOOL_COMPLETED', actionName: 'get_chapter_content', actionId: 'read-1', actionLabel: '读取章节「初入」', status: 'SUCCESS', resultSummary: longResult }],
  [1950, { type: 'CONTENT_DELTA', resultSummary: '已完成场景梳理。' }],
  [2200, { type: 'CONTENT_DELTA', resultSummary: '正在准备下一步。' }],
  [3200, { type: 'CONTENT_DELTA', resultSummary: '**已提交回答。**' }],
  [3400, { type: 'STEP_COMPLETED', actionName: 'STEP_COMPLETED', status: 'COMPLETED' }],
  [3600, { type: 'RUN_COMPLETED', stepId: null, actionName: 'RUN_COMPLETED', status: 'COMPLETED' }],
].map(([delay, item], index) => [delay, { ...baseItem, ...item, id: `stream-run:${index + 1}`, sequence: index + 1 }])
const elapsed = () => observed.start ? Date.now() - observed.start : 0
const visible = () => trace.filter(([delay]) => elapsed() >= delay).map(([, item]) => item)
const response = (res, data) => { res.writeHead(200, { 'Content-Type': 'application/json' }); res.end(JSON.stringify({ success: true, data })) }
const assetProposal = { id: 23, changeSetId: 'asset-proposal', kind: 'PROJECT_TASK', projectId: 1, chapterId: 5,
  runId: 'task-approval-run', stepId: 'director', expiresAt: at,
  proposed: { operationType: 'EXTRACT_CHAPTER_ASSETS', resourceId: 5 } }
const currentAssetProposal = () => ({ ...assetProposal, status: observed.assetApproved ? 'APPLIED' : 'PENDING',
  taskRunId: observed.assetApproved ? 'asset-child-run' : null })
const assistantRequests = []
const assistantConversation = { id: 1, conversationId: 'project-1-chat', projectId: 1, title: '项目创作' }
const projectTurns = {
  1: [
    { id: 0, kind: 'DIRECTION', content: '创作导演脚本', status: 'RUNNING', createdAt: at, stages: [
      { id: 20, stageKey: 'performance_director', agent: '演出导演', model: '导演模型', chapterId: 5, chapterTitle: '初入', status: 'RUNNING' },
    ] },
    { id: 1, kind: 'EDIT', content: '更新剧本设定', status: 'COMPLETED', createdAt: at, stages: [] },
    { id: 2, kind: 'IMPORT', content: '导入剧本《庭院故事》 · 2 章', status: 'COMPLETED', createdAt: at, stages: [
      { id: 1, agent: '剧本导入', summary: '完成 2 章导入', status: 'COMPLETED' },
      { id: 2, stageKey: 'story_analyst', agent: '剧本解析', model: '解析模型 A', chapterId: 5, chapterTitle: '初入', summary: '已整理人物关系与世界背景', status: 'COMPLETED' },
      { id: 3, stageKey: 'screenwriter', agent: '剧本编剧', model: '编剧模型 B', chapterId: 5, chapterTitle: '初入', summary: '生成 2 个场次，进入资产识别', status: 'COMPLETED' },
      { id: 4, stageKey: 'chapter_asset_extractor', agent: '章节资产识别师', chapterId: 5, chapterTitle: '初入', runId: 'assets-a', summary: '识别 3 项资产', status: 'COMPLETED' },
      { id: 5, stageKey: 'asset_visual_designer', agent: '资产视觉设定师', chapterId: 5, chapterTitle: '初入', runId: 'assets-a', summary: '完成 4 份形态设定', status: 'COMPLETED' },
      { id: 6, stageKey: 'asset_visual_designer', agent: '资产视觉设定师', chapterId: 6, chapterTitle: '夜色', runId: 'assets-b', summary: '完成 1 份形态设定', status: 'COMPLETED' },
    ] },
    { id: 3, kind: 'EXTRACT_CHAPTER_ASSETS', content: '重新识别《初入》的资产', status: 'ACTIVE', createdAt: at,
      runId: 'stream-run', stages: [{ id: 10, stageKey: 'chapter_asset_extractor', runId: 'stream-run', chapterId: 5, agent: '章节资产识别师', model: '识别模型 C', chapterTitle: '初入',
        startedAt: at, status: 'RUNNING', summary: '正在核对已有角色与场景' }] },
  ],
  2: [],
}
const timelineReads = []
const thoughtReads = []
const chapterFixture = { id: 5, analysisStatus: 'COMPLETED', writingStatus: 'COMPLETED', productionMode: 'OPTIMIZED', sceneCount: 1, rawContentLength: 18, title: '初入', chapterNumber: 1, revision: 2, sourceType: 'MANUAL',
  rawContent: '庭院里的灯火亮了。\n有人推开了院门。', synopsis: '主角回到庭院。' }
const nextChapterFixture = { id: 6, productionMode: 'ORIGINAL', writingStatus: 'SKIPPED', sceneCount: 1, rawContentLength: 82, title: '夜色', chapterNumber: 2, synopsis: '夜幕降临。' }
const chapterScript = { synopsis: '道人推开院门。', scenes: [{
  id: 'scene-a', title: '夜归', location: '庭院', time: '深夜', realityMode: 'PHYSICAL',
  source: '有人推开了院门。', addition: '用落叶衔接脚步。', content: [
    { id: 'a', type: 'ACTION', text: '风卷起地上的落叶。', origin: 'AI' },
    { id: 'b', type: 'DIALOGUE', text: '有人吗？', speaker: '道长', emotion: '试探', origin: 'AI' },
    { id: 'c', type: 'ACTION', text: '有人推开了院门。', origin: 'SOURCE' },
  ],
}] }
const completeStage = { status: 'COMPLETED', model: '文本模型 A', startedAt: at, finishedAt: at }
const production = {
  version: 1, editionNumber: 0, sourceRevision: 2, mode: null, ready: false, canEdit: true, edited: false, scriptCurrent: false,
  analysis: completeStage, writing: { status: 'RUNNING', startedAt: at, model: '编剧模型 B' }, summary: '解析完成。', script: null,
}
const chapterAssetsFixture = [
  { id: 11, assetKind: 'CHARACTER', fields: { displayName: '清虚道长', roleLabel: '主角', overview: '守护庭院的修士。' },
    aliases: ['清虚'], sourceClues: ['守护庭院'], roleImportance: 'PRIMARY',
    variants: [
      { id: 31, stateName: '常态', description: '灰发束冠，青色长袍。', anchors: ['白玉簪'], clue: '', relation: '', actions: '', revision: 1 },
      { id: 32, stateName: '蒙面态', description: '黑布遮面，外披灰斗篷。', anchors: ['青铜扣'], clue: '夜归', relation: '', actions: '', revision: 3 },
    ],
    occurrences: [{ variantId: 32, origin: 'SOURCE', quote: '有人推开了院门。' }],
    visuals: [{ id: 21, visualKind: 'FRONT', displayName: '正面', prompt: '国风设定图' }] },
  { id: 12, assetKind: 'SCENE', fields: { displayName: '庭院', locationDescription: '山脚的旧庭院' }, visuals: [] },
  { id: 13, assetKind: 'PROP', fields: { displayName: '古剑', materialDescription: '青铜' }, visuals: [] },
]

const maskedDesign = [
  '【身份与体态】身形颀长。', '【五官与神态】眉眼平静。', '【发型与发饰】黑巾束发。',
  '【服饰与配饰】黑布遮面，外披灰斗篷。衣领缀青铜扣。', '【配色与材质】靛蓝细麻衬里。',
  '【姿态与动作】双臂自然下垂。', '【光影与构图】正面全身，背景简洁。',
].join('\n')
const modelPrompt = '【题材风格】仙侠｜斗篷暗纹如云气流转，青铜扣收束宽大的领口。\n' + maskedDesign
const imageViews = [
  { id: 1, name: '正面全身', visualKind: 'FRONT', prompt: '正面全身，留出完整鞋履。', sortOrder: 1, enabled: true },
  { id: 2, name: '正面半身', visualKind: 'FRONT', prompt: '正面半身，肩膀入镜。', sortOrder: 2, enabled: true },
  { id: 3, name: '侧面全身', visualKind: 'SIDE', prompt: '正侧面站姿。', sortOrder: 3, enabled: true },
]
const api = http.createServer(async (req, res) => {
  res.setHeader('Access-Control-Allow-Origin', '*')
  res.setHeader('Access-Control-Allow-Headers', 'Authorization,Content-Type')
  res.setHeader('Access-Control-Allow-Methods', 'GET,POST,PUT,DELETE,OPTIONS')
  if (req.method === 'OPTIONS') { res.writeHead(204); res.end(); return }
  const url = new URL(req.url, 'http://fixture')
  if (url.pathname.endsWith('/projects/presets/art-styles')) {
    response(res, ['2D 手绘', '3D 动画', '2D 水墨', '2D 赛璐璐', '3D 卡通', '3D 电影 CG', '写实电影', '2D 漫画', '2.5D 半写实绘景']
      .map((name, i) => ({ key: 'preset-' + i, name, enabled: true, imagePromptZh: name + '，以形状、明暗层次和笔触表现体积与空间，保留远近虚实。',
        description: '造型由线条、色块和笔触表现。角色、场景与道具可分别指定表现手法。',
        previewUrl: i ? '' : '/assets/art-styles/anime_cn.jpg', negativePromptZh: '摄影质感、过度锐化' })))
    return
  }
  if (url.pathname.endsWith('/uploads/images')) {
    req.resume()
    response(res, { url: 'https://test.invalid/art.jpg', path: '/uploads/art-style-references/1/art.jpg',
      previewUrl: '/assets/art-styles/cg.jpg' }); return
  }
  if (url.pathname.endsWith('/ai-provider-configs/models')) {
    req.resume()
    response(res, [{ id: 'agnes-image-custom', name: 'agnes-image-custom' }]); return
  }
  if (url.pathname.endsWith('/ai-provider-configs/7') && req.method === 'PUT') {
    let body = ''
    for await (const chunk of req) body += chunk
    observed.updatedProvider = JSON.parse(body)
    response(res, { ...observed.updatedProvider, id: 7 }); return
  }
  if (url.pathname.endsWith('/ai-provider-configs')) {
    if (req.method === 'POST') {
      let body = ''
      for await (const chunk of req) body += chunk
      observed.createdProvider = JSON.parse(body)
      response(res, { ...observed.createdProvider, id: 6 }); return
    }
    response(res, [{ id: 2, enabled: true, modelType: 'TEXT', defaultConfig: true, name: '识图模型', defaultModel: '视觉模型 A' },
      { id: 3, enabled: true, modelType: 'IMAGE', name: '生图', capabilities: ['TEXT', 'IMAGE'], defaultModel: 'image-model' },
      { id: 7, enabled: true, modelType: 'TEXT', providerType: 'AGNES', baseUrl: 'https://example.invalid',
        name: '待补全', defaultModel: observed.updatedProvider?.defaultModel, hasApiKey: true },
      { id: 4, enabled: true, modelType: 'TEXT', name: '长文本', defaultModel: '编剧模型 B' },
      { id: 5, enabled: false, modelType: 'TEXT', name: '已停用模型' }]); return
  }
  if (url.pathname.endsWith('/agent-profiles/model-options')) {
    response(res, [{ configId: 2, name: '识图模型', model: '视觉模型 A', assistantDefault: true },
      { configId: 4, name: '长文本', model: '编剧模型 B', assistantDefault: false }]); return
  }
  if (url.pathname.endsWith('/agent-profiles/model-settings')) {
    if (req.method === 'PUT') {
      let body = ''
      for await (const chunk of req) body += chunk
      observed.agentPreference = JSON.parse(body)
      response(res, observed.agentPreference); return
    }
    response(res, [
      ['manga_director', '项目管理助手', '读取项目内容、提出剧本和资产变更，等待用户审批后继续。'],
      ['story_analyst', '剧本解析', '按章节梳理故事进展、人物关系和悬念，更新项目概述与本章结尾状态。'],
      ['screenwriter', '剧本编剧', '依据当章原文、项目概述和反馈，将剧情组织成连贯的场次、动作与对白。'],
      ['chapter_asset_extractor', '章节资产识别师', '识别本章制作稿中的角色、场景和道具，并将其加入项目和章节。'],
      ['asset_visual_designer', '资产视觉设定师', '根据剧本中的出场依据、形态和项目画风，补充可复用的视觉特征与空间关系。'],
      ['storyboard_planner', '剧本分镜', '按本章制作稿规划场次与剧情段，关联原有对白和出场形态。'],
      ['performance_director', '演出导演', '结合分镜、项目画风和所选参考图，编排连续的表演、运镜、对白与音效。'],
    ].map(([profileKey, displayName, description]) => ({ profileKey, displayName, description,
      configId: observed.agentPreference?.profileKey === profileKey ? observed.agentPreference.configId : null,
      availableConfigIds: profileKey === 'story_analyst' ? [2] : observed.updatedProvider ? [2, 4, 7] : [2, 4] })))
    return
  }
  if (req.method === 'POST' && (url.pathname.endsWith('/projects/art-styles/analyze') || url.pathname.endsWith('/projects'))) {
    let body = ''
    for await (const chunk of req) body += chunk
    if (url.pathname.endsWith('/analyze')) {
      observed.styleAnalysis = JSON.parse(body)
      response(res, '冷色调，厚涂笔触，明暗交界清晰。')
    } else {
      observed.projectSettings = JSON.parse(body)
      response(res, observed.projectSettings)
    }
    return
  }
  if (url.pathname.includes('/projects/1/studio/storyboards/')) {
    response(res, await boardResponse(req, url, chapterScript, completeStage)); return
  }
  if (url.pathname.endsWith('/projects/1/studio/style')) {
    response(res, { style: '【统一画风】水墨淡彩', theme: '仙侠', url: '/uploads/art-style-references/1/art.jpg', preview: '/assets/art-styles/cg.jpg' }); return
  }
  if (url.pathname.endsWith('/projects/presets/image-views')) {
    response(res, imageViews.filter(item => item.enabled)); return
  }
  if (url.pathname.includes('/admin/system-config/image-views')) {
    if (req.method === 'GET') { response(res, imageViews); return }
    const id = Number(url.pathname.split('/').at(-1)) || imageViews.length + 1
    if (req.method === 'DELETE') {
      imageViews.splice(imageViews.findIndex(item => item.id === id), 1)
      response(res, null); return
    }
    let text = ''
    for await (const chunk of req) text += chunk
    const view = { ...JSON.parse(text), id }
    if (req.method === 'POST') imageViews.push(view)
    else imageViews[imageViews.findIndex(item => item.id === id)] = view
    response(res, view); return
  }
  if (url.pathname.endsWith('/assets/reference-visuals')) {
    response(res, [{ visualId: 22, assetId: 11, assetKind: 'CHARACTER', assetName: '清虚道长',
      visualName: '侧面', visualKind: 'SIDE', previewUrl: '/assets/art-styles/anime_cn.jpg' }])
    return
  }
  if (url.pathname.endsWith('/assets/11/image-prompt') && req.method === 'POST') {
    let body = ''
    for await (const chunk of req) body += chunk
    observed.imagePrompt = JSON.parse(body)
    if (observed.imagePrompt.instruction === '失败用例') {
      res.writeHead(409, { 'Content-Type': 'application/json' })
      res.end(JSON.stringify({ success: false, message: '模型未返回图片提示词，请重试' })); return
    }
    response(res, { prompt: modelPrompt, variantId: 32 }); return
  }
  if (url.pathname.endsWith('/assets/11/visuals') && req.method === 'POST') {
    let text = ''
    for await (const chunk of req) text += chunk
    observed.imageDraft = JSON.parse(text)
    response(res, { id: 24 }); return
  }
  if (url.pathname.endsWith('/assets/11/variants/32') && req.method === 'PUT') {
    let text = ''
    for await (const chunk of req) text += chunk
    observed.editedVariant = JSON.parse(text)
    const variant = chapterAssetsFixture[0].variants[1]
    Object.assign(variant, observed.editedVariant, { revision: variant.revision + 1, edited: true })
    response(res, variant); return
  }
  if (url.pathname.endsWith('/projects/1/overview')) {
    response(res, {
      project: { id: 1, name: '庭院故事', visualTheme: '古风', aspectRatio: '16:9', updatedAt: at },
      artStyle: { name: '2D 水墨', description: '运用墨色浓淡、干湿笔触和纸本肌理表现空间。' },
      boards: { chapters: 0, beats: 0, scripts: 0, active: 0 },
      chapters: [chapterFixture], workflowStage: 'SCRIPT',
      pipeline: { hasScript: true, chapterCount: 1, totalWordCount: 18, sceneCount: 1, assetReadyCount: 0, totalAssetCount: 0,
        characterCount: 0, sceneAssetCount: 0, propCount: 0 },
      assets: { items: [], readyCount: 0, totalCount: 0, characterCount: 0, sceneCount: 0, propCount: 0 },
      attention: { pendingApprovalCount: 0, activeRunCount: 0, waitingRunCount: 0, activeScriptTaskCount: 0, scriptTasks: [], runs: [] },
    }); return
  }
  if (url.pathname.endsWith('/projects/1/studio/story-overview')) {
    response(res, { overview: { story: '守夜人在空院中听见了陌生人的脚步。' }, coverage: '第 1 章', completedChapters: 1, totalChapters: 1,
      revision: 1, editedFields: [], processing: false, editable: true }); return
  }
  if (url.pathname.endsWith('/projects/1/workspace')) {
    response(res, { project: { id: 1, name: '庭院故事' }, script: { id: 3,
      chapters: [observed.savedChapter || chapterFixture, nextChapterFixture, { id: 7, title: '尚未解析', analysisStatus: 'FAILED' }] } }); return
  }
  if (url.pathname.endsWith('/projects/1/script/chapters/5')) {
    if (req.method === 'PUT') {
      let body = ''
      for await (const chunk of req) body += chunk
      observed.chapterWrite = JSON.parse(body)
      observed.savedChapter = { ...chapterFixture, ...observed.chapterWrite, revision: 3 }
      Object.assign(production, { version: production.version + 1, sourceRevision: 3, ready: false, scriptCurrent: false,
        analysis: { status: 'STALE' }, writing: { status: 'STALE' } })
    }
    response(res, observed.savedChapter || chapterFixture); return
  }
  if (url.pathname.endsWith('/projects/1/script/chapters/5/assets')) {
    response(res, chapterAssetsFixture); return
  }
  if (url.pathname.endsWith('/projects/1/script/chapters/6/assets')) {
    response(res, [{ id: 14, assetKind: 'CHARACTER', fields: { displayName: '守夜人' }, visuals: [] }]); return
  }
  if (url.pathname.endsWith('/projects/1/script/chapters/5/assets/extraction')) {
    response(res, observed.extraction); return
  }
  if (url.pathname.includes('/projects/1/studio/screenplays/5')) {
    if (url.pathname.endsWith('/editions')) {
      response(res, Array.from({ length: production.editionNumber }, (_, i) => {
        const editionNumber = production.editionNumber - i
        return { id: editionNumber + 100, editionNumber, current: i === 0, createdAt: at,
          model: '编剧模型 B', sourceRevision: 2, edited: editionNumber === 2 }
      })); return
    }
    if (url.pathname.endsWith('/editions/101')) { response(res, chapterScript); return }
    if (url.pathname.endsWith('/editions/102')) { response(res, observed.manualScript); return }
    if (req.method !== 'GET') {
      let body = ''
      for await (const chunk of req) body += chunk
      observed.lastChange = JSON.parse(body)
      production.version++
      if (url.pathname.endsWith('/original')) {
        Object.assign(production, { mode: 'ORIGINAL', ready: true, writing: { status: 'SKIPPED' } })
      } else if (url.pathname.endsWith('/editions/101/restore')) {
        Object.assign(production, { script: chapterScript, mode: 'OPTIMIZED', editionNumber: 3, edited: false })
      } else if (url.pathname.endsWith('/render')) {
        observed.renderCount++
        Object.assign(production, { mode: null, writing: { status: 'PENDING' }, ready: false })
      } else if (req.method === 'PUT') {
        const script = structuredClone(observed.lastChange.script)
        script.scenes[0].content.forEach((line, i) => { if (!line.id) line.id = 'extra-' + i })
        observed.manualScript = script
        Object.assign(production, { script, edited: true, editionNumber: 2, ready: true, mode: 'OPTIMIZED', writing: completeStage })
      }
    }
    response(res, production); return
  }
  if (url.pathname.endsWith('/outputs')) {
    response(res, [{ label: '院门', content: '{"script":"青石阶上的落叶","endState":"门半开"}' }])
    return
  }
  if (url.pathname.endsWith('/thoughts')) {
    const turnId = Number(url.pathname.split('/').at(-2))
    thoughtReads.push(turnId)
    const director = projectTurns[1][0]
    response(res, turnId === 2 ? [
      { id: 1, stageId: 2, text: '解析记录：院门口有脚印。' },
      { id: 2, stageId: 3, text: '编剧记录：以脚步声开场。' },
      { id: 3, stageId: 4, text: '识别记录：沿用道长。' },
      { id: 4, stageId: 5, label: '清虚道长 · 常态', text: '设定记录：保留白玉簪。' },
      { id: 5, stageId: 5, label: '清虚道长 · 蒙面态', text: '设定记录：用青铜扣固定斗篷。' },
    ] : turnId === 0 && director.status === 'COMPLETED'
      ? [{ id: 6, stageId: 20, label: '院门', text: '导演记录：先给院门特写。' }] : [])
    return
  }
  if (url.pathname.endsWith('/assistant/timeline')) {
    const projectId = Number(url.pathname.split('/').at(-3))
    const beforeId = Number(url.searchParams.get('beforeId'))
    const turns = projectTurns[projectId]
    const activeRun = turns.find(turn => turn.kind === 'ASSISTANT_CHAT' && turn.status === 'ACTIVE')
    const items = beforeId ? turns.filter(turn => turn.id < beforeId) : turns.filter(turn => turn.id > 1)
    response(res, { items, conversationId: projectId === 1 || turns.length ? 'project-' + projectId + '-chat' : null,
      activeRun: activeRun ? { runId: activeRun.runId, status: activeRun.status } : null,
      nextBeforeId: projectId === 1 && !beforeId ? 2 : null })
    return
  }
  if (url.pathname.endsWith('/creative-conversations')) {
    response(res, [assistantConversation, { ...assistantConversation, id: 2, conversationId: 'past', title: '旧项目对话' },
      { id: 3, conversationId: 'generic', title: '其他问题' }]); return
  }
  if (url.pathname.endsWith('/creative-conversations/generic/messages')) {
    response(res, { conversation: { id: 3, conversationId: 'generic', title: '其他问题' },
      messages: [{ id: 1, role: 'USER', projectionKey: 'generic-1', content: '普通会话历史' }] })
    return
  }
  if (url.pathname.endsWith('/creative-runs') && req.method === 'POST') {
    let body = ''
    for await (const chunk of req) body += chunk
    const request = JSON.parse(body)
    if (request.operationType === 'GENERATE_ASSET_IMAGE') {
      observed.generatedVisual = request.target.resourceId
      response(res, { runId: 'generate-image', status: 'COMPLETED' }); return
    }
    if (request.operationType === 'ASSISTANT_CHAT') {
      assistantRequests.push(request)
      const id = 3 + assistantRequests.length
      const turn = { id, kind: request.operationType, content: request.instruction, createdAt: at, stages: [],
        runId: 'assistant-run-' + id, status: id === 4 ? 'ACTIVE' : 'COMPLETED',
        answer: id === 4 ? null : '收到第 ' + assistantRequests.length + ' 条创作请求。' }
      projectTurns[request.projectId].push(turn)
      response(res, { runId: turn.runId, conversationId: 'project-' + request.projectId + '-chat',
        projectId: request.projectId, status: turn.status }); return
    }
    res.writeHead(400); res.end(); return
  }
  if (url.pathname.endsWith('/creative-runs/activity')) { response(res, false); return }
  if (url.pathname.includes('/creative-runs/assistant-run-')) {
    const turn = Object.values(projectTurns).flat().find(item => item.runId && url.pathname.includes('/' + item.runId))
    if (url.pathname.endsWith('/cancel')) {
      observed.stopped = turn.runId
      turn.status = 'CANCELLED'
      turn.answer = '已停止本轮对话。'
    }
    if (url.pathname.endsWith('/events')) {
      res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-store' })
      res.flushHeaders()
    } else if (url.pathname.endsWith('/timeline')) {
      const items = [{ ...baseItem, id: turn.runId + ':1', runId: turn.runId, type: 'CONTENT_DELTA', sequence: 1,
        resultSummary: turn.answer || '正在检查角色资料。' }]
      if (turn.id === 5) {
        items[0].sequence = 2
        items.unshift({ ...baseItem, id: turn.runId + ':reasoning', runId: turn.runId, type: 'REASONING_DELTA',
          sequence: 1, resultSummary: '本次对话的模型分析。' })
      }
      response(res, { items, throughSequence: items.length, hasMore: false })
    } else response(res, { runId: turn.runId, status: turn.status, throughSequence: turn.id === 5 ? 2 : 1, operationType: turn.kind, projectId: 1 })
    return
  }
  if (url.pathname.endsWith('/generation-jobs/unknown-job/acknowledge-unknown')) {
    let body = ''
    for await (const chunk of req) body += chunk
    observed.verifiedOrder = JSON.parse(body)
    response(res, {}); return
  }
  if (url.pathname.endsWith('/generation-jobs') && url.searchParams.get('runId') === 'unknown-image') {
    response(res, [{ jobId: 'unknown-job', status: observed.verifiedOrder ? 'FAILED' : 'UNKNOWN',
      errorMessage: observed.verifiedOrder ? '已结束本地等待' : '未收到响应' }]); return
  }
  if (url.pathname.includes('/creative-runs/unknown-image')) {
    if (url.pathname.endsWith('/events')) {
      res.writeHead(200, { 'Content-Type': 'text/event-stream' }); res.end()
    } else if (url.pathname.endsWith('/timeline')) {
      response(res, { items: [], throughSequence: 0, hasMore: false })
    } else response(res, { runId: 'unknown-image', projectId: 1, status: 'WAITING', throughSequence: 0,
      operationType: 'GENERATE_ASSET_IMAGE' })
    return
  }
  if (url.pathname.includes('/creative-runs/assets-')) {
    const id = url.pathname.includes('/assets-a') ? 'assets-a' : 'assets-b'
    if (url.pathname.endsWith('/events')) {
      res.writeHead(200, { 'Content-Type': 'text/event-stream' }); res.end()
    } else if (url.pathname.endsWith('/timeline')) {
      timelineReads.push(id)
      response(res, { items: [{ ...baseItem, id: id + ':1', runId: id, type: 'CONTENT_DELTA', sequence: 1,
        resultSummary: id === 'assets-a' ? '第一章运行详情。' : '第二章运行详情。' }], throughSequence: 1, hasMore: false })
    } else response(res, { runId: id, projectId: 1, status: 'COMPLETED', throughSequence: 1,
      operationType: 'EXTRACT_CHAPTER_ASSETS' })
    return
  }
  if (url.pathname.endsWith('/creative-change-sets/asset-proposal/decision')) {
    observed.assetApproved = true
    response(res, { status: 'APPROVED', taskRunId: 'asset-child-run' }); return
  }
  if (url.pathname.endsWith('/creative-change-sets/asset-proposal')) { response(res, currentAssetProposal()); return }
  if (url.pathname.endsWith('/creative-change-sets') && url.searchParams.get('runId') === 'task-approval-run') {
    response(res, [currentAssetProposal()]); return
  }
  if (url.pathname.endsWith('/creative-runs/asset-child-run')) {
    response(res, { runId: 'asset-child-run', projectId: 1, status: 'COMPLETED' }); return
  }
  const runId = 'stream-run'
  if (url.pathname.endsWith('/events')) {
    if (!observed.start) observed.start = Date.now()
    res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-store' }); res.flushHeaders()
    const timers = []
    const after = Number(url.searchParams.get('afterSequence') || url.searchParams.get('after') || 0)
    for (const [delay, activity] of trace) {
      if (activity.sequence <= after) continue
      timers.push(setTimeout(() => {
        const envelope = { runId, sequence: activity.sequence, eventType: activity.type, activity }
        res.write(`event: creative-event\ndata: ${JSON.stringify(envelope)}\n\n`)
        if (activity.type === 'RUN_COMPLETED') res.end()
      }, Math.max(0, delay - elapsed())))
    }
    req.on('close', () => timers.forEach(clearTimeout)); return
  }
  if (url.pathname.endsWith('/timeline')) {
    const after = Number(url.searchParams.get('afterSequence') || 0)
    const items = visible().filter((item) => item.sequence > after)
    response(res, { items, throughSequence: items.at(-1)?.sequence || after, recoveryWatermark: visible().length, hasMore: false }); return
  }
  if (/\/creative-runs\/[^/]+$/.test(url.pathname)) {
    response(res, { runId, operationType: 'EXTRACT_CHAPTER_ASSETS', throughSequence: visible().length, status: elapsed() >= 3600 ? 'COMPLETED' : 'ACTIVE',
      triggerSource: 'MANUAL', startedAt: at }); return
  }
  response(res, [])
})
await new Promise((ready) => api.listen(0, '127.0.0.1', ready))
const baseUrl = `http://127.0.0.1:${api.address().port}`
const vite = await createServer({ configFile: false, plugins: [react(), tailwindcss()], mode: 'test',
  resolve: { alias: { '@': resolve('src') } },
  define: { 'import.meta.env.VITE_API_BASE_URL': JSON.stringify(`${baseUrl}/api/v1`) },
  server: { host: '127.0.0.1', port: 0 } })
await vite.listen()
const origin = `http://127.0.0.1:${vite.httpServer.address().port}`
const browser = await chromium.launch(process.env.MANGA_BROWSER_EXECUTABLE
  ? { executablePath: process.env.MANGA_BROWSER_EXECUTABLE, headless: true }
  : { channel: process.env.MANGA_BROWSER_CHANNEL || 'msedge', headless: true })
const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
await page.addInitScript(() => localStorage.setItem('manga.locale', 'zh-CN'))
const errors = []
page.on('pageerror', (error) => errors.push(error.message))
try {
  page.setDefaultTimeout(7000)
  const button = name => page.getByRole('button', { name, exact: true })
  await page.goto(origin + '/test/fixtures/creative-process.html?view=ai-settings')
  const imageCard = page.getByRole('article').filter({ has: page.getByRole('heading', { name: '生图', exact: true }) })
  await imageCard.getByText('图片模型', { exact: true }).waitFor()
  assert.equal(await imageCard.getByText('文本模型', { exact: true }).count(), 0)
  await button('添加服务').first().click()
  await page.getByRole('button', { name: /Agnes AI/ }).click()
  const modelType = page.getByRole('combobox', { name: '模型类型' })
  const modelId = page.locator('#ai-config-model')
  await modelType.getByText('文本模型').waitFor()
  await modelType.click()
  await page.getByRole('option', { name: '图片模型' }).click()
  await page.locator('#ai-config-api-key').fill('fixture-only')
  await button('获取模型').click()
  await page.getByRole('option', { name: 'agnes-image-custom' }).click()
  assert.equal(await modelId.inputValue(), 'agnes-image-custom')
  await modelType.click()
  await page.getByRole('option', { name: '文本模型' }).click()
  assert.equal(await modelId.inputValue(), 'agnes-image-custom')
  await modelId.fill('   ')
  await button('保存').click()
  await page.getByRole('dialog').getByText('请选择或填写模型 ID').waitFor()
  assert.equal(observed.createdProvider, undefined)
  await modelId.fill('my-chat-model')
  await page.screenshot({ path: resolve(output, 'agnes-text.png') })
  await button('保存').click()
  await page.getByRole('dialog').waitFor({ state: 'hidden' })
  assert.equal(observed.createdProvider.providerType, 'AGNES')
  assert.equal(observed.createdProvider.modelType, 'TEXT')
  assert.equal(observed.createdProvider.defaultModel, 'my-chat-model')
  await button('Agent 模型').click()
  const missingModel = page.getByText('待补全 · 未填写模型 ID')
  await missingModel.waitFor()
  await page.screenshot({ path: resolve(output, 'incomplete-model.png') })
  await button('编辑').click()
  await modelId.fill('agnes-3.0-pro')
  await button('保存').click()
  await missingModel.waitFor({ state: 'hidden' })
  assert.equal(observed.updatedProvider.defaultModel, 'agnes-3.0-pro')
  const writerModel = page.getByRole('combobox', { name: '剧本编剧' })
  await writerModel.click()
  await page.getByRole('option', { name: /agnes-3.0-pro/ }).waitFor()
  assert.equal(await page.getByRole('option').count(), 4)
  await page.getByRole('option', { name: /编剧模型 B/ }).click()
  await button('让剧本编剧跟随默认').waitFor()
  assert.deepEqual(observed.agentPreference, { profileKey: 'screenwriter', configId: 4 })
  await page.reload()
  await button('Agent 模型').click()
  await writerModel.getByText(/编剧模型 B/).waitFor()
  await page.screenshot({ path: resolve(output, 'agent-models.png') })
  await page.getByRole('combobox', { name: '剧本解析' }).click()
  assert.equal(await page.getByRole('option').count(), 2)
  await page.keyboard.press('Escape')
  await page.getByRole('listbox').waitFor({ state: 'hidden' })
  await page.setViewportSize({ width: 390, height: 844 })
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth))
  await page.screenshot({ path: resolve(output, 'agent-models-mobile.png'), fullPage: true })
  await button('让剧本编剧跟随默认').click()
  await writerModel.getByText('跟随默认').waitFor()
  assert.deepEqual(observed.agentPreference, { profileKey: 'screenwriter', configId: null })
  await page.setViewportSize({ width: 1440, height: 1000 })
  await page.goto(origin + '/test/fixtures/creative-process.html?view=project-settings')
  await page.getByLabel('项目名称').fill('庭院故事')
  await button('仙侠').click()
  await button('2D 手绘').click()
  const stylePrompt = page.getByLabel('生图画风提示词')
  const presetText = await stylePrompt.inputValue()
  assert.match(presetText, /^2D 手绘/)
  await page.screenshot({ path: resolve(output, 'project-settings.png') })
  await stylePrompt.fill('我修改的画风')
  await button('恢复预设').click()
  assert.equal(await stylePrompt.inputValue(), presetText)
  const saveSettings = async () => {
    const saved = page.waitForResponse(r => r.url().endsWith('/projects') && r.request().method() === 'POST')
    await button('保存').click()
    await saved
    return observed.projectSettings
  }
  assert.equal((await saveSettings()).artStyleImagePrompt, '')
  assert.equal(observed.projectSettings.artStyleImageUrl, '')
  assert.equal(observed.projectSettings.visualTheme, '仙侠')
  await button('2.5D 半写实绘景').click()
  assert.match(await stylePrompt.inputValue(), /^2.5D/)
  await stylePrompt.fill('本项目手写画风')
  assert.equal((await saveSettings()).artStyleImagePrompt, '本项目手写画风')
  await page.getByText('从参考图提取画风').click()
  await page.locator('fieldset input[type=file]').setInputFiles(resolve('public/assets/art-styles/cg.jpg'))
  await page.getByRole('combobox', { name: '画风解析模型' }).getByText('视觉模型 A').waitFor()
  assert.equal(observed.styleAnalysis, undefined)
  await button('AI 解析画风').click()
  await button('撤销解析').waitFor()
  assert.deepEqual(observed.styleAnalysis, { imageUrl: '/uploads/art-style-references/1/art.jpg', modelConfigId: 2 })
  assert.match(await stylePrompt.inputValue(), /厚涂/)
  await button('撤销解析').click()
  assert.equal(await stylePrompt.inputValue(), '本项目手写画风')
  await button('AI 解析画风').click()
  await button('撤销解析').waitFor()
  await page.screenshot({ path: resolve(output, 'project-style-analysis.png') })
  assert.equal((await saveSettings()).artStyle, 'custom')
  assert.equal(observed.projectSettings.artStyleImagePrompt, await stylePrompt.inputValue())
  await page.setViewportSize({ width: 390, height: 844 })
  assert.ok(await page.getByRole('dialog').evaluate(el => el.scrollWidth <= el.clientWidth))
  await stylePrompt.scrollIntoViewIfNeeded()
  await page.screenshot({ path: resolve(output, 'project-style-mobile.png') })
  await page.setViewportSize({ width: 1440, height: 1000 })

  // The conversation uses the same event order for streaming and replay, with transient folds.
  observed.start = 0
  await page.goto(`${origin}/test/fixtures/creative-process.html?view=conversation`)
  const thought = page.getByRole('button', { name: /^思考/ })
  await thought.waitFor()
  assert.equal(await thought.getAttribute('aria-expanded'), 'true')
  await page.locator('.conversation-thought .xmd-tail').waitFor()
  await page.waitForFunction(() => document.querySelector('.conversation-thought-toggle')?.getAttribute('aria-expanded') === 'false')
  await page.getByRole('button', { name: /读取章节「初入」/ }).click()
  await page.getByRole('button', { name: '展开工具结果' }).waitFor()
  await page.getByRole('button', { name: '展开工具结果' }).click()
  await page.getByText('第 36 段摘要', { exact: true }).scrollIntoViewIfNeeded()
  await page.getByRole('button', { name: '收起结果' }).click()
  await thought.click()
  await page.getByText('供应商返回的分析摘要。', { exact: true }).waitFor()
  await page.getByText('已提交回答。', { exact: true }).waitFor()
  await page.goto(`${origin}/test/fixtures/creative-process.html?view=history`)
  await page.getByRole('button', { name: /读取章节「初入」/ }).waitFor()
  await page.getByText('已提交回答。', { exact: true }).waitFor()
  assert.equal(await page.getByText('已提交回答。', { exact: true }).count(), 1)
  const userTurns = page.getByRole('article', { name: '你', exact: true })
  const shortTurn = userTurns.filter({ hasText: '请继续完善这段剧本。' })
  const longTurn = userTurns.filter({ hasText: '第 18 行创作要求' })
  const assistantAvatar = page.getByRole('article', { name: '项目管理助手' }).locator('.conversation-avatar')
  assert.equal(await shortTurn.getByRole('button').count(), 0, 'short messages do not need a disclosure')
  assert.equal(await longTurn.locator('img.conversation-avatar').evaluate((image) => image.complete && image.naturalWidth > 0), true)
  await assistantAvatar.waitFor()
  for (const size of [{ width: 390, height: 844 }, { width: 1440, height: 1000 }]) {
    await page.setViewportSize(size)
    const left = await assistantAvatar.boundingBox()
    const right = await longTurn.locator('img.conversation-avatar').boundingBox()
    assert.ok(left.x < 30 && size.width - right.x - right.width < 40, 'avatars stay close to opposite edges')
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth), true)
  }
  const content = longTurn.locator('.conversation-user-content')
  const expand = longTurn.getByRole('button', { name: '展开消息' })
  await expand.waitFor()
  assert.equal(await expand.getAttribute('aria-expanded'), 'false')
  assert.ok(await content.evaluate((element) => element.scrollHeight > element.clientHeight), 'the original text overflows the preview')
  await expand.click()
  const collapse = longTurn.getByRole('button', { name: '收起消息' })
  assert.equal(await collapse.getAttribute('aria-expanded'), 'true')
  assert.ok(await content.evaluate((element) => element.scrollHeight === element.clientHeight), 'expanding shows the whole message')
  await collapse.click()
  assert.equal(await expand.getAttribute('aria-expanded'), 'false')

  await page.goto(`${origin}/test/fixtures/creative-process.html?view=conversation&run=task-approval-run`)
  await page.getByText('确认启动「识别章节资产」？', { exact: true }).waitFor()
  await page.getByRole('button', { name: '确认执行' }).click()
  await page.getByRole('button', { name: /识别章节资产/ }).click()
  await page.getByText('任务状态 · 已完成').waitFor()
  await page.getByRole('button', { name: '查看任务详情' }).waitFor()

  observed.start = 0
  await page.goto(`${origin}/test/fixtures/creative-process.html?view=project-task`)
  await page.getByRole('button', { name: '打开项目管理助手' }).click()
  const projectTaskList = page.getByRole('region', { name: '项目任务', exact: true })
  const directory = page.getByRole('navigation', { name: '项目会话' })
  const garden = directory.getByRole('button', { name: '庭院故事 · 项目任务' })
  const sea = directory.getByRole('button', { name: '海上明月 · 项目任务' })
  await projectTaskList.getByText('导入剧本《庭院故事》 · 2 章', { exact: true }).waitFor()
  assert.equal(await garden.count(), 1)
  assert.equal(await sea.count(), 1)
  assert.equal(await garden.getAttribute('aria-current'), 'true')
  assert.equal(await directory.getByRole('button', { name: /在庭院故事新建会话|旧项目对话|项目创作/ }).count(), 0)
  assert.equal(await projectTaskList.getByRole('article', { name: '你', exact: true }).count(), 2)
  const imported = projectTaskList.getByRole('article', { name: '项目管理助手' }).filter({ hasText: '导入剧本' })
  assert.match(await imported.innerText(), /剧本解析.*解析模型 A.*剧本编剧.*编剧模型 B.*章节资产识别师.*识别 3 项资产.*资产视觉设定师.*完成 4 份形态设定/s)
  assert.equal(timelineReads.length, 0, 'history uses the summary without loading every run')
  assert.deepEqual(thoughtReads, [], 'collapsed history never fetches model analysis')
  await projectTaskList.getByRole('article', { name: '你', exact: true }).first().evaluate(element => element.scrollIntoView({ block: 'start' }))
  await page.screenshot({ path: resolve(output, 'project-assistant.png'), fullPage: true })
  await imported.getByRole('button', { name: /初入.*运行详情/ }).click()
  await imported.getByText('第一章运行详情。').waitFor()
  await imported.getByText('设定记录：用青铜扣固定斗篷。').waitFor()
  const pickCall = imported.getByRole('combobox', { name: '选择模型调用' })
  await pickCall.evaluate(element => element.scrollIntoView({ block: 'center' }))
  await page.screenshot({ path: resolve(output, 'project-thoughts.png'), fullPage: true })
  await pickCall.click()
  await page.getByRole('option', { name: /清虚道长 · 常态/ }).click()
  await imported.getByText('设定记录：保留白玉簪。').waitFor()
  await pickCall.click()
  await page.getByRole('option', { name: /剧本解析/ }).click()
  await imported.getByText('解析记录：院门口有脚印。').waitFor()
  await imported.getByRole('button', { name: /夜色.*运行详情/ }).click()
  await imported.getByText('第二章运行详情。').waitFor()
  await imported.getByText('本次运行没有可展示的模型思考内容。').waitFor()
  assert.deepEqual(thoughtReads, [2], 'opening another chapter shares the same turn request')
  assert.equal(await imported.getByText('解析记录：院门口有脚印。').count(), 1)
  assert.equal(await imported.getByText('第一章运行详情。').count(), 1)
  await imported.getByRole('button', { name: /初入.*收起详情/ }).click()
  await imported.getByRole('button', { name: /夜色.*收起详情/ }).click()
  await projectTaskList.getByRole('button', { name: '加载更早消息' }).click()
  await projectTaskList.getByText('更新剧本设定', { exact: true }).waitFor()
  const directorTurn = projectTaskList.getByRole('article', { name: '项目管理助手' }).filter({ hasText: '演出导演' })
  await directorTurn.getByRole('button', { name: '运行详情' }).click()
  await directorTurn.getByText('等待模型返回分析内容…').waitFor()
  projectTurns[1][0].status = projectTurns[1][0].stages[0].status = 'COMPLETED'
  await directorTurn.getByText('导演记录：先给院门特写。').waitFor()
  await directorTurn.getByRole('button', { name: '模型原始输出' }).click()
  await directorTurn.getByText(/青石阶上的落叶/).waitFor()
  await directorTurn.getByRole('button', { name: '收起详情' }).click()
  assert.equal(await projectTaskList.getByText('导入剧本《庭院故事》 · 2 章', { exact: true }).count(), 1)

  const approvalMode = page.getByRole('combobox', { name: '审批方式' })
  const composer = page.getByRole('textbox', { name: '创作需求' })
  const selection = page.getByRole('combobox', { name: '当前项目' })
  const form = page.locator('form').filter({ has: composer })
  await approvalMode.getByText('完全访问权限', { exact: true }).waitFor()
  async function sendAssistantRequest(text) {
    const accepted = page.waitForResponse((result) => result.url().endsWith('/creative-runs') && result.request().method() === 'POST')
    await composer.fill(text)
    await page.getByRole('button', { name: '发送', exact: true }).click()
    await accepted
    await projectTaskList.getByText(text, { exact: true }).waitFor()
  }

  const taskTurn = projectTaskList.getByRole('article', { name: '项目管理助手' }).filter({ hasText: '识别章节资产' })
  await composer.fill('本项目的未提交草稿')
  await garden.click()
  assert.equal(await composer.inputValue(), '本项目的未提交草稿')
  await taskTurn.getByRole('button', { name: '运行详情', exact: true }).click()
  await taskTurn.getByRole('button', { name: '停止', exact: true }).waitFor()
  const taskThought = taskTurn.getByRole('button', { name: /思考/ })
  await taskThought.waitFor()
  assert.equal(await taskThought.getAttribute('aria-expanded'), 'true')
  const chatModel = page.getByRole('combobox', { name: '对话模型' })
  await chatModel.getByText('跟随设置 · 视觉模型 A').waitFor()
  await chatModel.click()
  await page.getByRole('option', { name: /编剧模型 B/ }).click()
  await sendAssistantRequest('画一张角色图')
  assert.equal(assistantRequests[0].modelConfigId, 4)
  await chatModel.getByText('跟随设置 · 视觉模型 A').waitFor()
  await projectTaskList.getByText('正在检查角色资料。', { exact: true }).waitFor()
  await taskTurn.getByRole('button', { name: /读取章节「初入」/ }).waitFor()
  assert.equal(await taskThought.getAttribute('aria-expanded'), 'false')
  assert.equal(await page.getByRole('button', { name: '停止', exact: true }).count(), 2, 'manual task and project chat remain independent')
  await form.getByRole('button', { name: '停止', exact: true }).click()
  await projectTaskList.getByText('已停止本轮对话。', { exact: true }).waitFor()
  assert.equal(observed.stopped, 'assistant-run-4')
  await taskTurn.getByRole('button', { name: '收起详情' }).click()
  await approvalMode.getByText('完全访问权限', { exact: true }).waitFor()
  assert.equal(assistantRequests[0].autoApplyChanges, true)
  assert.equal(assistantRequests[0].autoApproveRiskyChanges, true)
  await approvalMode.click()
  await page.getByRole('option', { name: /请求批准/ }).click()
  await sendAssistantRequest('再画一张角色图，先确认')
  await projectTaskList.getByText('收到第 2 条创作请求。', { exact: true }).waitFor()
  const chatDetails = projectTaskList.getByRole('article', { name: '项目管理助手' }).filter({ hasText: '收到第 2 条创作请求。' })
  await chatDetails.getByRole('button', { name: '运行详情' }).click()
  await chatDetails.getByText('本次对话的模型分析。').waitFor()
  assert.equal(await chatDetails.getByRole('button', { name: /^思考/ }).getAttribute('aria-expanded'), 'true')
  await chatDetails.getByRole('button', { name: '收起详情' }).click()
  assert.equal(assistantRequests[1].modelConfigId, null)
  assert.equal(assistantRequests[1].autoApplyChanges, false)
  assert.equal(assistantRequests[1].autoApproveRiskyChanges, false)
  assert.deepEqual(assistantRequests.map(item => item.conversationId), ['project-1-chat', 'project-1-chat'])
  await approvalMode.getByText('完全访问权限', { exact: true }).waitFor()
  assert.equal(await projectTaskList.getByText('再画一张角色图，先确认', { exact: true }).count(), 1)
  await directory.getByRole('button', { name: '其他问题' }).click()
  await page.getByText('普通会话历史', { exact: true }).waitFor()
  assert.equal(await projectTaskList.count(), 0)
  await directory.getByRole('button', { name: '新建会话' }).click()
  await page.getByText('今天要创作什么？').waitFor()
  await sea.click()
  await projectTaskList.getByText(/导入剧本或在下方发送需求/).waitFor()
  assert.doesNotMatch(await projectTaskList.innerText(), /庭院故事|初入|角色图/)
  await sendAssistantRequest('规划海上明月的角色')
  await projectTaskList.getByText('收到第 3 条创作请求。', { exact: true }).waitFor()
  assert.equal(assistantRequests[2].conversationId, null)
  assert.equal(assistantRequests[2].projectId, 2)

  await page.getByRole('button', { name: '关闭助手' }).click()
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('manga:open-creative-task', {
    detail: { projectId: 1, runId: 'assets-b' },
  })))
  await imported.getByText('第二章运行详情。').waitFor()
  assert.equal(await page.getByRole('dialog').count(), 1)
  assert.equal(await imported.getByRole('button', { name: /夜色.*收起详情/ }).count(), 1)
  await sea.click()
  await page.reload()
  await page.getByRole('button', { name: '打开项目管理助手' }).click()
  await projectTaskList.getByText('再画一张角色图，先确认', { exact: true }).waitFor()
  assert.equal(await projectTaskList.getByText('画一张角色图', { exact: true }).count(), 1)
  assert.doesNotMatch(await projectTaskList.innerText(), /海上明月/)
  await page.setViewportSize({ width: 390, height: 844 })
  await selection.click()
  await page.getByRole('option', { name: /海上明月/ }).click()
  await projectTaskList.getByText('规划海上明月的角色', { exact: true }).waitFor()
  assert.doesNotMatch(await projectTaskList.innerText(), /庭院故事|初入|角色图/)
  await selection.click()
  await page.getByRole('option', { name: /庭院故事/ }).click()
  await projectTaskList.getByText('再画一张角色图，先确认', { exact: true }).waitFor()
  await imported.getByRole('button', { name: /初入.*运行详情/ }).click()
  await imported.getByText('设定记录：用青铜扣固定斗篷。').waitFor()
  await pickCall.evaluate(element => element.scrollIntoView({ block: 'center' }))
  await page.screenshot({ path: resolve(output, 'project-thoughts-mobile.png'), fullPage: true })
  assert.equal(await projectTaskList.evaluate(element => element.scrollWidth <= element.clientWidth + 1), true)
  await imported.getByRole('button', { name: /初入.*收起详情/ }).click()
  assert.equal(await projectTaskList.evaluate(element => element.scrollWidth <= element.clientWidth + 1), true)
  await page.locator('.task-center-scroll').evaluate(element => { element.scrollTop = element.scrollHeight })
  await page.getByRole('button', { name: '返回最新' }).waitFor({ state: 'hidden' })
  await page.screenshot({ path: resolve(output, 'project-assistant-mobile.png'), fullPage: true })
  projectTurns[1].push({ id: 10, kind: 'GENERATE_ASSET_IMAGE', content: '生成角色正面图', status: 'UNKNOWN',
    createdAt: at, runId: 'unknown-image', stages: [{ id: 31, stageKey: 'image', startedAt: at,
      agent: '图片生成', status: 'UNKNOWN', runId: 'unknown-image' }] })
  await page.getByRole('button', { name: '关闭助手' }).click()
  await page.evaluate(() => window.dispatchEvent(new CustomEvent('manga:open-creative-task', {
    detail: { projectId: 1, runId: 'unknown-image' },
  })))
  const unconfirmed = projectTaskList.getByRole('article', { name: '项目管理助手' }).filter({ hasText: '待核对供应商订单' })
  await unconfirmed.getByText('未收到响应', { exact: true }).waitFor()
  assert.doesNotMatch(await unconfirmed.innerText(), /正在创建图像|已等待|正在排队/)
  assert.equal(await unconfirmed.getByRole('button', { name: '停止', exact: true }).count(), 0)
  assert.equal(await projectTaskList.evaluate(element => element.scrollWidth <= element.clientWidth + 1), true)
  await unconfirmed.getByRole('button', { name: '已核对，关闭等待' }).click()
  await projectTaskList.getByText('已结束本地等待', { exact: true }).waitFor()
  assert.equal(observed.verifiedOrder.checkedSupplier, true)
  await page.setViewportSize({ width: 1440, height: 1000 })

  await page.goto(origin + '/test/fixtures/creative-process.html?view=script-chapter&overview', { waitUntil: 'networkidle' })
  await page.getByText('守夜人在空院中听见了陌生人的脚步。').waitFor()
  await page.getByText('2D 水墨', { exact: true }).waitFor()
  await page.getByText('首稿完成后自动识别资产并补充视觉设定。', { exact: false }).waitFor()
  assert.doesNotMatch(await page.locator('body').innerText(), /后续章节改编|允许解析时联网|手动启动/)
  assert.equal(await page.locator('textarea[placeholder*="改编要求"]').count(), 0)
  await page.screenshot({ path: resolve(output, 'project-overview.png'), fullPage: true })

  await page.goto(`${origin}/test/fixtures/creative-process.html?view=script-chapter`, { waitUntil: 'networkidle' })
  const chapterOverview = page.getByRole('region', { name: '章节剧本' })
  await chapterOverview.getByRole('button', { name: '识别资产', exact: true }).waitFor()
  assert.doesNotMatch(await chapterOverview.innerText(), /data is undefined|刷新状态/)
  observed.extraction = { runId: 'asset-extraction', status: 'FAILED', errorMessage: '上次资产识别失败' }
  await page.reload()
  const restartExtraction = chapterOverview.getByRole('button', { name: '重新识别', exact: true })
  await restartExtraction.waitFor()
  assert.doesNotMatch(await chapterOverview.innerText(), /上次资产识别失败|查看任务/)
  assert.equal(observed.renderCount, 0)
  assert.equal(await restartExtraction.isDisabled(), true)
  await chapterOverview.getByText('编剧模型 B').waitFor()
  await chapterOverview.getByText(/已等待 \d+:\d+/).waitFor()
  production.writing = { status: 'FAILED', error: '模型暂时不可用' }
  await chapterOverview.getByText('模型暂时不可用').waitFor()
  await page.getByRole('button', { name: '重试失败阶段' }).click()
  await chapterOverview.getByText('等待中').waitFor()
  observed.extraction = { runId: 'auto-assets', status: 'RUNNING', progress: {
    storyVersion: production.version, startedAt: at, identifiedAt: at, designStartedAt: at,
    recognitionModel: '识别模型 C', designModel: '设定模型 D', targetLabel: '守夜人 · 常态',
    assetCount: 3, designDone: 1, designTotal: 3,
  } }
  Object.assign(production, { script: chapterScript, editionNumber: 1, mode: 'OPTIMIZED', writing: completeStage, ready: true, scriptCurrent: true })
  await page.getByText('风卷起地上的落叶。', { exact: true }).waitFor()
  assert.equal(observed.renderCount, 1)
  assert.equal(observed.lastChange.expectedVersion, 1)
  const historyButton = chapterOverview.getByRole('button', { name: '历史稿' })
  assert.equal(await historyButton.count(), 0)
  await chapterOverview.getByText('v1', { exact: true }).waitFor()
  await chapterOverview.getByText('识别模型 C').waitFor()
  await chapterOverview.getByText('设定模型 D').waitFor()
  await chapterOverview.getByText('视觉设定 · 1/3').waitFor()
  await chapterOverview.getByText('守夜人 · 常态').waitFor()
  assert.equal(await chapterOverview.getByRole('button', { name: '设定中' }).isDisabled(), true)
  await page.screenshot({ path: resolve(output, 'asset-progress.png'), fullPage: true })
  observed.extraction.status = 'FAILED'
  observed.extraction.errorMessage = '设定生成中断'
  await chapterOverview.getByRole('button', { name: '继续设定' }).waitFor()
  assert.doesNotMatch(await chapterOverview.innerText(), /设定生成中断|查看任务/)
  await chapterOverview.getByText('失败', { exact: true }).waitFor()
  await page.screenshot({ path: resolve(output, 'asset-resume.png'), fullPage: true })
  assert.match(await chapterOverview.innerText(), /风卷起地上的落叶。.*有人吗？.*有人推开了院门。/s)
  await page.getByText('原文与改编说明').click()
  await page.getByText('用落叶衔接脚步。').waitFor()
  await page.screenshot({ path: resolve(output, 'optimized-script.png'), fullPage: true })
  await page.getByRole('button', { name: '编辑优化稿' }).click()
  const editor = page.getByRole('dialog', { name: '编辑优化剧本' })
  await editor.getByRole('textbox', { name: '对白', exact: true }).fill('有人在吗？')
  await editor.getByRole('button', { name: '添加动作' }).click()
  await editor.getByRole('textbox', { name: '动作', exact: true }).last().fill('院门吱呀一声。')
  await page.screenshot({ path: resolve(output, 'edit-script.png'), fullPage: true })
  await editor.getByRole('button', { name: '保存优化稿' }).click()
  await chapterOverview.getByText('院门吱呀一声。').waitFor()
  assert.equal(observed.lastChange.expectedVersion, 2)
  assert.deepEqual(observed.lastChange.script.scenes[0].content.map(line => line.id), ['a', 'b', 'c', ''])
  assert.equal(observed.lastChange.script.scenes[0].content[1].text, '有人在吗？')
  await page.setViewportSize({ width: 390, height: 844 })
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth), true)
  await page.screenshot({ path: resolve(output, 'optimized-script-mobile.png'), fullPage: true })
  await page.setViewportSize({ width: 1440, height: 1000 })
  await chapterOverview.getByRole('button', { name: '按原文制作' }).click()
  await page.getByRole('dialog', { name: '按原文制作？' }).getByRole('button', { name: '使用原文' }).click()
  await page.getByRole('region', { name: '剧本原文' }).waitFor()
  await chapterOverview.getByRole('button', { name: '使用优化稿' }).click()
  await chapterOverview.getByText('当前制作稿', { exact: false }).waitFor()
  await chapterOverview.getByRole('button', { name: '重新优化' }).click()
  await page.getByRole('textbox', { name: '优化要求' }).fill('只调整第一句对白。')
  await page.getByRole('button', { name: '开始优化' }).click()
  await page.getByRole('dialog').waitFor({ state: 'hidden' })
  assert.equal(observed.lastChange.feedback, '只调整第一句对白。')
  assert.equal(observed.lastChange.expectedVersion, 5)
  production.writing = { status: 'FAILED', error: '生成中断' }
  await chapterOverview.getByRole('button', { name: '恢复上次优化稿' }).click()
  await chapterOverview.getByText('当前制作稿', { exact: false }).waitFor()
  assert.equal(observed.lastChange.script.scenes[0].content[1].text, '有人在吗？')
  const historyDialog = page.getByRole('dialog', { name: '历史稿' })
  await historyButton.click()
  await historyDialog.getByText('有人吗？').waitFor()
  await historyDialog.getByRole('button', { name: '恢复此稿' }).click()
  await chapterOverview.getByText('v3', { exact: true }).waitFor()
  assert.deepEqual(observed.lastChange, { expectedVersion: 7 })
  await historyButton.click()
  await historyDialog.getByText('有人在吗？').waitFor()
  await historyDialog.getByRole('combobox').selectOption('101')
  await historyDialog.getByText('有人吗？').waitFor()
  await historyDialog.getByRole('button', { name: '关闭', exact: true }).last().click()
  await page.getByRole('tab', { name: '概览' }).click()
  await page.getByText('来自优化剧本').waitFor()
  await page.getByText('道人推开院门。').waitFor()
  await page.getByRole('tab', { name: '原文' }).click()
  const chapterSource = page.getByRole('region', { name: '剧本原文' })
  await chapterSource.getByText('庭院里的灯火亮了。', { exact: false }).waitFor()
  assert.equal(await chapterSource.getByRole('textbox').count(), 0)
  assert.equal(await page.getByRole('complementary', { name: '章节资产' }).isVisible(), true)
  await chapterSource.getByRole('button', { name: '删除章节' }).click()
  await page.getByRole('dialog', { name: /^(Delete chapter|删除章节)$/ })
    .getByRole('button', { name: /^(Cancel|取消)$/ }).click()
  await chapterSource.getByRole('button', { name: '编辑章节' }).click()
  await chapterSource.getByRole('textbox', { name: '正文' }).fill('庭院的灯火已经熄灭。')
  await chapterSource.getByRole('button', { name: '保存章节' }).click()
  await chapterSource.getByRole('textbox', { name: '正文' }).waitFor({ state: 'hidden' })
  await chapterSource.getByText('庭院的灯火已经熄灭。', { exact: true }).waitFor()
  assert.equal(await chapterSource.getByRole('textbox').count(), 0)
  assert.equal(observed.chapterWrite.expectedRevision, chapterFixture.revision)
  assert.equal('scenes' in observed.chapterWrite, false)
  await chapterOverview.getByRole('button', { name: '更新剧本' }).waitFor()
  assert.equal(await restartExtraction.isDisabled(), true)
  await page.getByRole('tab', { name: '优化剧本' }).click()
  await chapterOverview.getByText('未用于当前制作', { exact: false }).waitFor()
  assert.equal(await chapterOverview.getByRole('button', { name: '编辑优化稿' }).count(), 0)
  await historyButton.click()
  await historyDialog.getByText('对应的原文版本不同，仅可查看。').waitFor()
  assert.equal(await historyDialog.getByRole('button', { name: '恢复此稿' }).isDisabled(), true)
  await page.keyboard.press('Escape')
  await page.getByRole('tab', { name: '概览' }).click()
  const stages = page.getByRole('navigation', { name: '项目创作阶段' })
  await stages.getByRole('button', { name: '分镜', exact: true }).click()
  await checkStoryboard(page, output)
  assert.equal(await chapterOverview.count(), 0)
  await stages.getByRole('button', { name: '剧本', exact: true }).click()
  await chapterOverview.waitFor()
  Object.assign(production, { canEdit: false, analysis: completeStage, writing: completeStage, ready: true, scriptCurrent: true })
  await page.reload()
  await page.getByText('来自优化剧本').waitFor()
  assert.equal(await restartExtraction.count(), 0)
  assert.equal(await chapterOverview.getByRole('button', { name: '重新优化' }).count(), 0)
  await page.getByRole('tab', { name: '原文' }).click()
  assert.equal(await chapterSource.getByRole('button', { name: '编辑章节' }).isDisabled(), true)

  await page.goto(`${origin}/test/fixtures/creative-process.html?view=image-prompt`)
  const model = page.getByRole('combobox', { name: '生图模型' })
  await model.click()
  await page.getByRole('option', { name: /图像模型 A/ }).click()
  await page.getByText(/1248.*832/).first().waitFor()
  assert.equal(await page.getByRole('button', { name: '选择参考图' }).count(), 0)
  await model.click()
  await page.getByRole('option', { name: /图像模型 B/ }).click()
  await page.getByText(/1024.*1024/).first().waitFor()
  await page.getByRole('button', { name: '选择参考图' }).waitFor()
  await page.getByRole('button', { name: '完整原文' }).click()
  const promptField = page.getByPlaceholder('直接输入提示词，用【模块名】分段。')
  const instruction = page.getByLabel('提示词生成要求')
  assert.equal(await promptField.inputValue(), '已有设定词')
  await button('AI 生成提示词').waitFor()
  for (const name of ['资产形态', '视图模板', '补充要求', '按设定重填']) {
    assert.equal(await page.getByText(name, { exact: true }).count(), 0)
  }
  await button('AI 生成提示词').click()
  await button('撤销').waitFor()
  assert.deepEqual(observed.imagePrompt, { visualKind: 'FRONT', displayName: '正面', instruction: '', referenceRoles: [] })
  const themeLine = (await promptField.inputValue()).split('\n')[0]
  assert.match(themeLine, /^【题材风格】仙侠｜.*修仙问道与江湖侠义/)
  assert.doesNotMatch(themeLine, /斗篷|青铜扣|白玉簪/)
  const maskedPrompt = themeLine + '\n' + maskedDesign
  assert.equal(await promptField.inputValue(), maskedPrompt)
  await button('撤销').click()
  assert.equal(await promptField.inputValue(), '已有设定词')
  await promptField.fill('清虚道长，灰发束冠，青色长袍。')
  assert.equal(await promptField.inputValue(), '清虚道长，灰发束冠，青色长袍。')
  await page.setViewportSize({ width: 390, height: 844 })
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth), true)
  await page.screenshot({ path: resolve(output, 'asset-prompt-mobile.png'), fullPage: true })

  await page.setViewportSize({ width: 1440, height: 1000 })
  await page.goto(`${origin}/test/fixtures/creative-process.html?view=image-prompt&create`)
  const choose = async (label, option) => {
    await page.getByRole('combobox', { name: label }).click()
    await page.getByRole('option', { name: option }).click()
  }
  await page.getByText('已带入项目画风 · 可编辑').waitFor()
  await page.getByPlaceholder('正面全身', { exact: true }).waitFor()
  assert.equal((await promptField.inputValue()).split('\n')[1], themeLine)
  assert.match(await promptField.inputValue(), /水墨淡彩.*灰发束冠.*白玉簪.*留出完整鞋履/s)
  await button('锁定项目画风').click()
  const generatedBody = await promptField.inputValue()
  await button('分模块').click()
  assert.equal(await page.getByLabel('题材风格', { exact: true }).inputValue(), themeLine.replace('【题材风格】', ''))
  assert.equal(await page.getByPlaceholder(/性别、视觉年龄/).count(), 0)
  await page.screenshot({ path: resolve(output, 'prompt-sections.png') })
  await button('添加模块').click()
  await page.getByPlaceholder('模块名称').last().fill('气质')
  await page.getByLabel('气质', { exact: true }).fill('平和')
  await button('完整原文').click()
  assert.equal(await promptField.inputValue(), generatedBody + '\n【气质】平和')
  await button('分模块').click()
  await button('删除模块 气质').click()
  await button('完整原文').click()
  assert.equal(await promptField.inputValue(), generatedBody)
  await button('解除锁定').click()
  const originalText = await promptField.inputValue()
  const handwritten = '手写第一行\n\n保留这一行的内容和格式。'
  await promptField.fill(handwritten)
  await instruction.fill('失败用例')
  await button('AI 生成提示词').click()
  await page.getByText('模型未返回图片提示词，请重试').first().waitFor()
  assert.equal(await promptField.inputValue(), handwritten)
  await instruction.fill('只画蒙面态，衣领清晰')
  await page.getByText(/新要求尚未写入正文/).waitFor()
  assert.equal(await promptField.inputValue(), handwritten)
  await button('AI 生成提示词').click()
  await button('撤销').waitFor()
  const maskedRequest = { visualKind: 'FRONT', displayName: '', instruction: '只画蒙面态，衣领清晰', referenceRoles: [] }
  assert.deepEqual(observed.imagePrompt, maskedRequest)
  assert.equal(await promptField.inputValue(), maskedPrompt)
  await button('撤销').click()
  assert.equal(await promptField.inputValue(), handwritten)
  await promptField.fill(originalText)
  await button('锁定项目画风').click()
  await button('分模块').click()
  await page.getByLabel('题材风格', { exact: true }).fill('历史武侠')
  await button('完整原文').click()
  await button('AI 生成提示词').click()
  await button('撤销').waitFor()
  assert.deepEqual(observed.imagePrompt, maskedRequest)
  assert.equal(await promptField.inputValue(), '【题材风格】历史武侠\n' + maskedDesign)
  await button('解除锁定').click()
  assert.equal(await promptField.inputValue(), '【统一画风】水墨淡彩\n【题材风格】历史武侠\n' + maskedDesign)
  assert.doesNotMatch(await promptField.inputValue(), /灰发束冠|白玉簪|只画蒙面态/)
  assert.equal(observed.generatedVisual, undefined)
  await page.screenshot({ path: resolve(output, 'asset-ai-prompt.png') })
  await promptField.fill(handwritten)
  await choose('生图模型', /图像模型 A/)
  assert.equal(await promptField.inputValue(), handwritten)
  const generated = page.waitForResponse(response => response.url().endsWith('/creative-runs') && response.request().method() === 'POST')
  await page.getByRole('button', { name: '生成图片', exact: true }).click()
  await generated
  assert.equal(observed.generatedVisual, 24)
  assert.equal(observed.imageDraft.prompt, handwritten)
  assert.equal(observed.imageDraft.variantId, 32)
  assert.equal(observed.imageDraft.viewTemplateId, 1)
  assert.deepEqual([observed.imageDraft.imageWidth, observed.imageDraft.imageHeight], [1248, 832])
  assert.deepEqual(observed.imageDraft.references, [])
  assert.equal(observed.imageDraft.projectStyleReference, null)
  assert.equal(await page.getByRole('checkbox', { name: '使用项目画风参考图' }).count(), 0)

  await page.goto(origin + '/test/fixtures/creative-process.html?view=image-prompt&create')
  await page.getByText('已带入项目画风 · 可编辑').waitFor()
  await choose('生图模型', /图像模型 A/)
  await button('AI 生成提示词').click()
  await button('撤销').waitFor()
  const rewritten = await promptField.inputValue()
  assert.equal(rewritten, '【统一画风】水墨淡彩\n' + maskedPrompt)
  await button('分模块').click()
  assert.equal(await page.getByLabel('题材风格', { exact: true }).count(), 1)
  for (const title of ['身份与体态', '五官与神态', '发型与发饰', '服饰与配饰', '配色与材质', '姿态与动作', '光影与构图']) {
    assert.ok(await page.getByLabel(title, { exact: true }).inputValue())
  }
  await button('完整原文').click()
  const submitted = page.waitForResponse(r => r.url().endsWith('/creative-runs') && r.request().method() === 'POST')
  await button('生成图片').click()
  await submitted
  assert.equal(observed.imageDraft.prompt, rewritten)

  await page.goto(origin + '/test/fixtures/creative-process.html?view=image-prompt&create')
  await choose('生图模型', /图像模型 B/)
  const sendStyle = page.getByRole('checkbox', { name: '使用项目画风参考图' })
  await sendStyle.waitFor()
  assert.equal(await sendStyle.isChecked(), false)
  await promptField.fill(handwritten)
  await sendStyle.check()
  await page.getByText('实际发送 1 / 1 张').waitFor()
  await page.screenshot({ path: resolve(output, 'project-style-reference.png') })
  const draftSaved = page.waitForResponse(r => r.url().endsWith('/assets/11/visuals') && r.request().method() === 'POST')
  await button('保存草稿').click()
  await draftSaved
  assert.equal(observed.imageDraft.projectStyleReference, '/uploads/art-style-references/1/art.jpg')
  assert.deepEqual([observed.imageDraft.imageWidth, observed.imageDraft.imageHeight], [1536, 1024])
  const uses = page.getByRole('group', { name: '参考图用途', exact: true })
  assert.match(observed.imageDraft.prompt, /\n【参考图用途】@图片1（画风锚点）只参考画面媒介/)
  assert.equal(observed.imageDraft.prompt, handwritten + '\n' + await uses.textContent())

  await page.goto(origin + '/test/fixtures/creative-process.html?view=image-prompt&create')
  await choose('生图模型', /图像模型 C/)
  await sendStyle.check()
  await button('选择参考图').click()
  await page.getByRole('button', { name: /清虚道长.*侧面/ }).click()
  await button('确认选择').click()
  await button('主体 ↻').waitFor()
  assert.match(await uses.textContent(), /@图片1（主体一致）.*@图片2（画风锚点）/)
  await button('主体 ↻').click()
  await button('画风 ↻').click()
  assert.match(await uses.textContent(), /@图片1（场景联动）.*只参考背景空间.*@图片2（画风锚点）/)
  await promptField.fill('错误的上一稿，手托铜镜。')
  await instruction.fill('只画人身，@图片1 只参考背景。')
  await button('AI 生成提示词').click()
  await button('撤销').waitFor()
  assert.deepEqual(observed.imagePrompt, { visualKind: 'FRONT', displayName: '', instruction: '只画人身，@图片1 只参考背景。',
    referenceRoles: ['WORLD_ENV', 'STYLE_ANCHOR'] })
  assert.equal(await promptField.inputValue(), maskedPrompt)
  await uses.scrollIntoViewIfNeeded()
  await page.screenshot({ path: resolve(output, 'prompt-references.png') })
  await button('移除参考图 清虚道长').click()
  assert.match(await uses.textContent(), /^【参考图用途】@图片1（画风锚点）[^@]+$/)
  await sendStyle.uncheck()
  assert.equal(await uses.count(), 0)
  await instruction.fill('只画人身')
  const rewrittenAgain = page.waitForResponse(r => r.url().endsWith('/assets/11/image-prompt'))
  await button('AI 生成提示词').click()
  await rewrittenAgain
  assert.deepEqual(observed.imagePrompt, { visualKind: 'FRONT', displayName: '', instruction: '只画人身', referenceRoles: [] })

  await page.goto(`${origin}/test/fixtures/creative-process.html?view=script-chapter`)
  const settings = page.getByRole('region', { name: '视觉设定', exact: true })
  await settings.getByText('白玉簪').waitFor()
  await choose('设定形态', '蒙面态')
  await settings.getByText(/识别依据/).click()
  await settings.getByText(/有人推开了院门/).waitFor()
  await settings.getByRole('button', { name: '编辑视觉设定' }).click()
  await page.getByRole('textbox', { name: '外观描述' }).fill('黑布遮面，斗篷边缘有暗纹。')
  await page.getByRole('textbox', { name: '识别特征' }).fill('青铜扣\n靛蓝袖口')
  await page.getByRole('textbox', { name: '关系' }).fill('道长夜行时的装束')
  await page.getByRole('textbox', { name: '行为限制' }).fill('保持蒙面')
  await page.getByRole('button', { name: '保存设定', exact: true }).click()
  await settings.getByText('已手动修改').waitFor()
  assert.deepEqual(observed.editedVariant, {
    expectedRevision: 3, description: '黑布遮面，斗篷边缘有暗纹。', anchors: ['青铜扣', '靛蓝袖口'],
    relation: '道长夜行时的装束', actions: '保持蒙面',
  })
  await choose('设定形态', '常态')
  await settings.getByText('白玉簪').waitFor()
  await choose('设定形态', '蒙面态')
  await settings.getByText('靛蓝袖口').waitFor()
  await page.getByRole('button', { name: '角色设定图 添加生成', exact: true }).click()
  await page.getByPlaceholder('正面全身', { exact: true }).waitFor()
  assert.match(await promptField.inputValue(), /斗篷边缘有暗纹.*靛蓝袖口/s)
  assert.doesNotMatch(await promptField.inputValue(), /白玉簪|保持蒙面|道长夜行时的装束/)

  await page.goto(`${origin}/test/fixtures/creative-process.html?view=system-config`)
  await page.getByRole('tab', { name: '图片视图模板' }).click()
  await page.getByRole('button', { name: '新增模板' }).click()
  await page.getByLabel('模板名称').fill('水墨正面')
  await page.getByLabel('视图与构图').fill('人物居中，留白充足。')
  await page.getByRole('button', { name: '保存模板' }).click()
  await page.getByRole('button', { name: '编辑水墨正面' }).click()
  await page.getByRole('switch', { name: '允许项目选用' }).click()
  await page.getByRole('button', { name: '保存模板' }).click()
  await page.getByText('已停用', { exact: true }).waitFor()
  assert.equal(imageViews.at(-1).enabled, false)
  await page.screenshot({ path: resolve(output, 'image-view-templates.png'), fullPage: true })
  await page.getByRole('button', { name: '删除水墨正面' }).click()
  await page.getByRole('button', { name: '删除', exact: true }).click()
  await page.getByText('水墨正面', { exact: true }).waitFor({ state: 'hidden' })
  assert.equal(imageViews.length, 3)
  assert.deepEqual(errors, [])
  console.log('Browser checks passed for chat, tasks, scripts, assets, image models, storyboards and direction.')
  console.log(`Screenshots: ${output}`)
} catch (error) {
  console.error('浏览器运行异常', errors, (await page.locator('body').innerText()).slice(0, 650))
  throw error
} finally {
  await browser.close(); await vite.close()
  api.closeAllConnections(); await new Promise((done) => api.close(done))
}
