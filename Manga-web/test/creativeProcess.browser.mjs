import assert from 'node:assert/strict'
import http from 'node:http'
import { mkdir } from 'node:fs/promises'
import { resolve } from 'node:path'
import { createServer } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import { chromium } from 'playwright-core'

/** 真浏览器使用生产组件和真实 SSE 分段，仅替换本机测试 API，不读取用户登录状态。 */
const output = resolve('../Manga-server/target/creative-process-browser')
await mkdir(output, { recursive: true })
const observed = { start: 0, graphResponses: 0, decisions: [], confirmed: false }
const at = new Date(Date.now() - new Date().getTimezoneOffset() * 60_000).toISOString().slice(0, -1)
const baseItem = { runId: 'stream-run', parentStepId: 'root', stepId: 'worker', ownerEpoch: 1,
  agentName: '剧本解析师', agentVersion: 9, planId: 'plan-1', round: 1, occurredAt: at, resourceLinks: [] }
const longResult = ['章节正文已读取', ...Array.from({ length: 36 }, (_, index) => `第 ${index + 1} 段摘要`)].join('\n\n')
const trace = [
  [0, { type: 'STEP_STARTED', actionName: 'STEP_STARTED', status: 'RUNNING' }],
  [150, { type: 'CONTENT_DELTA', resultSummary: '正在读取章节并整理场景。' }],
  [350, { type: 'REASONING_DELTA', resultSummary: '供应商返回的分析摘要。' }],
  [1400, { type: 'TOOL_STARTED', actionName: 'get_chapter_content', actionId: 'read-1', actionLabel: '读取章节「初入」', status: 'RUNNING' }],
  [1750, { type: 'TOOL_COMPLETED', actionName: 'get_chapter_content', actionId: 'read-1', actionLabel: '读取章节「初入」', status: 'SUCCESS', resultSummary: longResult }],
  [1950, { type: 'CONTENT_DELTA', resultSummary: '已完成场景梳理。' }],
  [2200, { type: 'CONTENT_DELTA', resultSummary: '正在准备下一步。' }],
  [3200, { type: 'STEP_COMPLETED', actionName: 'STEP_COMPLETED', status: 'COMPLETED' }],
  [3400, { type: 'CONTENT_DELTA', stepId: 'root', parentStepId: null, planId: null, resultSummary: '**已提交回答。**' }],
  [3600, { type: 'RUN_COMPLETED', stepId: null, parentStepId: null, actionName: 'RUN_COMPLETED', status: 'COMPLETED' }],
].map(([delay, item], index) => [delay, { ...baseItem, ...item, id: `stream-run:${index + 1}`, sequence: index + 1 }])
const elapsed = () => observed.start ? Date.now() - observed.start : 0
const visible = () => trace.filter(([delay]) => elapsed() >= delay).map(([, item]) => item)
const response = (res, data) => { res.writeHead(200, { 'Content-Type': 'application/json' }); res.end(JSON.stringify({ success: true, data })) }
const assetProposal = { id: 23, changeSetId: 'asset-proposal', kind: 'PROJECT_TASK', projectId: 1, chapterId: 5,
  runId: 'task-approval-run', stepId: 'director', expiresAt: at,
  proposed: { operationType: 'EXTRACT_CHAPTER_ASSETS', resourceId: 5 } }
const currentAssetProposal = () => ({ ...assetProposal, status: observed.assetApproved ? 'APPLIED' : 'PENDING',
  taskRunId: observed.assetApproved ? 'asset-child-run' : null })
const promptDrafts = new Map()
const assistantRequests = []
const assistantConversation = { id: 1, conversationId: 'approval-mode-chat', projectId: 1, title: '项目创作' }
const chapterFixture = { id: 5, title: '初入', chapterNumber: 1, revision: 2, sourceType: 'MANUAL',
  rawContent: '庭院里的灯火亮了。\n有人推开了院门。', synopsis: '主角回到庭院。' }
const nextChapterFixture = { id: 6, title: '夜色', chapterNumber: 2, synopsis: '夜幕降临。' }
const chapterAssetsFixture = [
  { id: 11, assetKind: 'CHARACTER', fields: { displayName: '清虚道长', roleLabel: '主角', overview: '守护庭院的修士。' },
    visuals: [{ id: 21, visualKind: 'FRONT', displayName: '正面', prompt: '国风设定图' }] },
  { id: 12, assetKind: 'SCENE', fields: { displayName: '庭院', locationDescription: '山脚的旧庭院' }, visuals: [] },
  { id: 13, assetKind: 'PROP', fields: { displayName: '古剑', materialDescription: '青铜' }, visuals: [] },
]
const shotFixture = { id: 7, chapterId: 5, shotNumber: '1-1', title: '庭院开场', sceneName: '庭院',
  shotType: '中景', cameraMovement: '推进', durationSeconds: 5, content: '角色走入庭院。',
  dialogue: '', soundEffect: '', videoPrompt: '已有视频描述', status: 'DRAFT' }
const promptResults = {
  VIDEO_PROMPT: '庭院中景缓慢推进，角色低声说话，远处传来雨声。',
  SHOT_DIALOGUE: '雨快停了。',
  IMAGE_PROMPT: '灰发道长的国风角色设定正面。',
  IMAGE_NEGATIVE_PROMPT: '五官错位、四肢变形',
}

const api = http.createServer(async (req, res) => {
  res.setHeader('Access-Control-Allow-Origin', '*')
  res.setHeader('Access-Control-Allow-Headers', 'Authorization,Content-Type')
  res.setHeader('Access-Control-Allow-Methods', 'GET,POST,PUT,OPTIONS')
  if (req.method === 'OPTIONS') { res.writeHead(204); res.end(); return }
  const url = new URL(req.url, 'http://fixture')
  if (url.pathname.endsWith('/prompt-drafts') && req.method === 'POST') {
    let body = ''
    for await (const chunk of req) body += chunk
    const runId = `prompt-${promptDrafts.size + 1}`
    promptDrafts.set(runId, { request: JSON.parse(body), reads: 0 })
    response(res, { runId, status: 'QUEUED' }); return
  }
  if (url.pathname.includes('/prompt-drafts/')) {
    const runId = url.pathname.split('/').at(-1)
    const draft = promptDrafts.get(runId)
    draft.reads++
    const field = draft.request.field
    response(res, field === 'SHOT_SOUND_EFFECT' ? { runId, status: 'FAILED', errorMessage: '音效草稿生成失败' }
      : { runId, status: 'COMPLETED', value: promptResults[field] }); return
  }
  if (url.pathname.endsWith('/projects/1/workspace')) {
    response(res, { project: { id: 1, name: '庭院故事' }, script: { id: 3,
      chapters: [observed.savedChapter || chapterFixture, nextChapterFixture] } }); return
  }
  if (url.pathname.endsWith('/projects/1/script/chapters/5')) {
    if (req.method === 'PUT') {
      let body = ''
      for await (const chunk of req) body += chunk
      observed.chapterWrite = JSON.parse(body)
      observed.savedChapter = { ...chapterFixture, ...observed.chapterWrite, revision: 3 }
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
    response(res, { runId: 'asset-extraction', status: 'FAILED' }); return
  }
  if (url.pathname.endsWith('/projects/1/storyboard-shots')) { response(res, [observed.savedShot || shotFixture]); return }
  if (url.pathname.endsWith('/projects/1/storyboard-shots/7') && req.method === 'PUT') {
    let body = ''
    for await (const chunk of req) body += chunk
    observed.savedShot = { ...shotFixture, ...JSON.parse(body) }
    response(res, observed.savedShot); return
  }
  if (url.pathname.endsWith('/generation-jobs/video-options')) {
    response(res, [{ configId: 12, name: '测试视频', model: 'fixture-video' }]); return
  }
  if (url.pathname.endsWith('/creative-runs') && req.method === 'POST') {
    let body = ''
    for await (const chunk of req) body += chunk
    const request = JSON.parse(body)
    if (request.operationType === 'ASSISTANT_CHAT') {
      assistantRequests.push(request)
      response(res, { runId: 'approval-mode-run', conversationId: assistantConversation.conversationId,
        projectId: request.projectId, status: 'COMPLETED' }); return
    }
    observed.videoRun = request
    response(res, { runId: 'fixture-video-run' }); return
  }
  if (url.pathname.endsWith('/creative-runs') && url.searchParams.get('projectId') === '1') {
    response(res, { items: [{ id: 1, runId: 'stream-run', operationType: 'PARSE_SCRIPT', status: 'ACTIVE', createdAt: at }] }); return
  }
  if (url.pathname.endsWith('/creative-runs/activity')) { response(res, false); return }
  if (url.pathname.endsWith('/creative-conversations/approval-mode-chat/messages')) {
    response(res, { conversation: assistantConversation, messages: [], activeRun: null }); return
  }
  if (url.pathname.endsWith('/creative-runs/approval-mode-run')) {
    response(res, { runId: 'approval-mode-run', operationType: 'ASSISTANT_CHAT',
      projectId: 1, status: 'COMPLETED' }); return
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
  if (url.pathname.endsWith('/creative-runs/asset-child-run/graph')) {
    response(res, { nodes: [{ parentStepId: null, resultSummary: '本章已识别 3 项资产' }] }); return
  }
  const repair = url.pathname.includes('repair-run')
  const runId = repair ? 'repair-run' : 'stream-run'
  if (url.pathname.endsWith('/decide')) {
    let body = ''
    for await (const chunk of req) body += chunk
    observed.decisions.push(JSON.parse(body)); observed.confirmed = true
    response(res, { decisionId: 'decision-1', status: 'CONFIRMED' }); return
  }
  if (url.pathname.endsWith('/repair-decisions')) {
    response(res, repair ? [{ decisionId: 'decision-1', runId, sourcePlanId: 'plan-1', round: 1,
      candidateStepId: 'worker', reviewStepId: 'review', status: observed.confirmed ? 'CONFIRMED' : 'PENDING',
      issues: ['补充结尾的情绪收束'], candidate: { chapterId: 1, shots: [{ title: '庭院开场', sceneName: '庭院', shotType: '全景', durationSeconds: 5, content: '角色走入庭院。' }] },
      expiresAt: at }] : []); return
  }
  if (url.pathname.endsWith('/events')) {
    if (!observed.start) observed.start = Date.now()
    res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-store' }); res.flushHeaders()
    const timers = []
    if (repair) { res.write(': waiting for user decision\n\n'); req.on('close', () => res.end()); return }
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
    const items = repair ? [] : visible().filter((item) => item.sequence > after)
    response(res, { items, throughSequence: items.at(-1)?.sequence || after, recoveryWatermark: visible().length, hasMore: false }); return
  }
  if (url.pathname.endsWith('/graph')) {
    if (!repair) await new Promise((done) => setTimeout(done, 2200))
    observed.graphResponses++
    const complete = !repair && elapsed() >= 3200
    response(res, { runId, status: repair ? 'WAITING' : complete ? 'COMPLETED' : 'ACTIVE', throughSequence: visible().length,
      plans: [{ planId: 'plan-1', title: '章节创作', round: 1, status: complete ? 'COMPLETED' : 'MATERIALIZED' }],
      nodes: [{ stepId: 'worker', parentStepId: 'root', planId: 'plan-1', profile: 'script_parser', profileId: 'script_parser', profileVersion: 9,
        displayName: '剧本解析师', status: complete ? 'COMPLETED' : repair ? 'WAITING_REPAIR_CONFIRMATION' : 'RUNNING', ownerEpoch: 1,
        resultSummary: complete ? '这是已提交的最终报告。' : null, issues: [], dependsOn: [] }] }); return
  }
  if (/\/creative-runs\/[^/]+$/.test(url.pathname)) {
    response(res, { runId, operationType: 'PARSE_SCRIPT', status: repair ? 'WAITING' : elapsed() >= 3600 ? 'COMPLETED' : 'ACTIVE',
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
const errors = []
page.on('pageerror', (error) => errors.push(error.message))
try {
  await page.goto(`${origin}/test/fixtures/creative-process.html`)
  await page.getByText('正在读取章节并整理场景。', { exact: true }).waitFor({ timeout: 1800 })
  assert.equal(observed.graphResponses, 0, 'slow snapshot must not gate streamed text')
  await page.getByText('供应商返回的分析摘要。', { exact: true }).waitFor({ timeout: 1500 })
  await page.screenshot({ path: resolve(output, 'streaming-desktop.png'), fullPage: true })
  const agent = page.locator('[data-disclosure-id="agent:worker"] > button')
  await agent.click(); assert.equal(await agent.getAttribute('aria-expanded'), 'false')
  await page.waitForTimeout(1700)
  assert.equal(await agent.getAttribute('aria-expanded'), 'false', 'later deltas must respect manual collapse')
  await page.reload()
  await agent.waitFor(); assert.equal(await agent.getAttribute('aria-expanded'), 'false', 'refresh must restore collapse')
  await page.waitForTimeout(2500)
  const plan = page.locator('[data-disclosure-id="plan:plan-1"] > button')
  if (await plan.getAttribute('aria-expanded') === 'false') await plan.click()
  await agent.click()
  await page.getByRole('button', { name: '最终结果', exact: true }).click()
  await page.getByText('这是已提交的最终报告。', { exact: true }).waitFor()
  await page.setViewportSize({ width: 390, height: 844 })
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth), true, 'mobile layout must not overflow horizontally')
  await page.screenshot({ path: resolve(output, 'process-mobile.png'), fullPage: true })
  await page.getByRole('button', { name: '全部收起', exact: true }).click()
  assert.equal(await plan.getAttribute('aria-expanded'), 'false')

  await page.goto(`${origin}/test/fixtures/creative-process.html?run=repair-run`)
  await page.getByRole('button', { name: '确认修订', exact: true }).waitFor()
  await page.getByText('查看候选草稿', { exact: true }).click()
  await page.getByText('角色走入庭院。', { exact: true }).waitFor()
  await page.screenshot({ path: resolve(output, 'repair-mobile.png'), fullPage: true })
  await page.getByLabel('补充修订意见').fill('保留原有镜头结构')
  await page.getByRole('button', { name: '确认修订', exact: true }).click()
  await page.getByText('第 1 轮评审 · 已授权修订', { exact: true }).waitFor()
  assert.equal(observed.decisions.length, 1)
  assert.equal(observed.decisions[0].action, 'CONFIRM_REPAIR')
  assert.equal(observed.decisions[0].comment, '保留原有镜头结构')

  // The conversation uses the same event order for streaming and replay, with transient folds.
  observed.start = 0
  await page.goto(`${origin}/test/fixtures/creative-process.html?view=conversation`)
  const worker = page.getByRole('button', { name: /剧本解析师/ })
  const thought = page.getByRole('button', { name: /^思考/ })
  await thought.waitFor()
  assert.equal(await thought.getAttribute('aria-expanded'), 'true')
  await page.locator('.conversation-thought .xmd-tail').waitFor()
  await page.waitForFunction(() => document.querySelector('.conversation-thought-toggle')?.getAttribute('aria-expanded') === 'false')
  await page.getByRole('button', { name: '展开工具结果' }).waitFor()
  await page.getByRole('button', { name: '展开工具结果' }).click()
  await page.getByText('第 36 段摘要', { exact: true }).scrollIntoViewIfNeeded()
  await page.getByRole('button', { name: '收起结果' }).click()
  await page.waitForFunction(() => document.querySelector('.conversation-worker-heading')?.getAttribute('aria-expanded') === 'false')
  await worker.click()
  await thought.click()
  await page.getByText('供应商返回的分析摘要。', { exact: true }).waitFor()
  await page.getByText('已提交回答。', { exact: true }).waitFor()
  await page.goto(`${origin}/test/fixtures/creative-process.html?view=history`)
  await worker.waitFor()
  assert.equal(await worker.getAttribute('aria-expanded'), 'false')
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
  await page.getByText('识别章节资产提案', { exact: true }).waitFor()
  assert.equal(await page.getByText('本章已识别 3 项资产', { exact: true }).count(), 0)
  await page.getByRole('button', { name: '确认并识别' }).click()
  await page.getByText('本章已识别 3 项资产', { exact: true }).waitFor()
  await page.getByRole('button', { name: '查看任务详情' }).waitFor()

  observed.start = 0
  await page.goto(`${origin}/test/fixtures/creative-process.html?view=project-task`)
  await page.getByRole('button', { name: '打开项目管理助手' }).click()
  const projectTaskList = page.getByRole('region', { name: '项目任务' })
  const projectTaskRow = projectTaskList.getByRole('button', { name: /剧本解析/ })
  await projectTaskRow.waitFor({ timeout: 5000 })
  const title = await projectTaskRow.locator('strong').boundingBox()
  const icon = await projectTaskRow.locator('.project-task-icon').boundingBox()
  assert.ok(Math.abs(title.y + title.height / 2 - icon.y - icon.height / 2) < 1, 'task title and icon share a center line')
  assert.equal(await projectTaskRow.locator('strong').evaluate((element) => getComputedStyle(element).fontSize), '12px')
  await projectTaskRow.click()
  const taskTurn = page.getByRole('article', { name: '项目管理助手' })
  await taskTurn.getByRole('heading', { name: '剧本解析' }).waitFor({ timeout: 5000 })
  await taskTurn.getByRole('button', { name: '停止', exact: true }).waitFor()
  const taskThought = taskTurn.getByRole('button', { name: /思考/ })
  await taskThought.waitFor()
  assert.equal(await taskThought.getAttribute('aria-expanded'), 'true')
  await taskTurn.getByRole('heading', { name: '读取章节「初入」' }).waitFor()
  assert.equal(await taskThought.getAttribute('aria-expanded'), 'false')
  await taskTurn.getByText('章节正文已读取', { exact: true }).waitFor()
  await taskTurn.getByText('任务与调度记录', { exact: true }).click()
  assert.equal(await taskTurn.locator('details.project-task-events').getAttribute('open'), '')
  await page.getByRole('button', { name: '返回项目任务' }).click()
  await projectTaskList.getByRole('button', { name: /剧本解析/ }).waitFor({ timeout: 5000 })

  await page.getByRole('button', { name: '在庭院故事新建会话' }).click()
  const approvalMode = page.getByRole('combobox', { name: '审批方式' })
  await approvalMode.getByText('完全访问权限', { exact: true }).waitFor()
  async function sendAssistantRequest(text) {
    const accepted = page.waitForResponse((result) => result.url().endsWith('/creative-runs') && result.request().method() === 'POST')
    await page.getByRole('textbox', { name: '创作需求' }).fill(text)
    await page.getByRole('button', { name: '发送', exact: true }).click()
    await accepted
  }
  await sendAssistantRequest('生成一个镜头')
  await approvalMode.getByText('完全访问权限', { exact: true }).waitFor()
  assert.equal(assistantRequests[0].autoApplyChanges, true)
  assert.equal(assistantRequests[0].autoApproveRiskyChanges, true)
  await approvalMode.click()
  await page.getByRole('option', { name: /请求批准/ }).click()
  await sendAssistantRequest('再生成一个镜头，先确认')
  assert.equal(assistantRequests[1].autoApplyChanges, false)
  assert.equal(assistantRequests[1].autoApproveRiskyChanges, false)
  await approvalMode.getByText('完全访问权限', { exact: true }).waitFor()

  await page.goto(`${origin}/test/fixtures/creative-process.html?view=script-chapter`)
  const chapterOverview = page.getByRole('region', { name: '章节概览' })
  const restartExtraction = chapterOverview.getByRole('button', { name: '重新识别', exact: true })
  await restartExtraction.waitFor()
  assert.ok((await restartExtraction.boundingBox()).height <= 30, 'asset extraction fits the compact chapter controls')
  const overviewBox = await chapterOverview.boundingBox()
  await chapterOverview.getByRole('button', { name: '查看原文' }).click()
  const chapterSource = page.getByRole('region', { name: '剧本原文' })
  await chapterSource.getByText('庭院里的灯火亮了。', { exact: false }).waitFor()
  const sourceBox = await chapterSource.boundingBox()
  assert.ok(Math.abs(overviewBox.x - sourceBox.x) < 1 && Math.abs(overviewBox.width - sourceBox.width) < 1,
    'source reading occupies the same center column as the overview')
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
  await chapterSource.getByRole('button', { name: '查看概览' }).click()
  await chapterOverview.waitFor()

  await page.goto(`${origin}/test/fixtures/creative-process.html?view=shot-prompt-draft`)
  const rightTabs = page.getByRole('group', { name: '分镜右侧面板' })
  const assetTab = rightTabs.getByRole('button', { name: '资产', exact: true })
  const videoTab = rightTabs.getByRole('button', { name: '视频', exact: true })
  await assetTab.click()
  const shotAssets = page.getByRole('region', { name: '章节资产' })
  await shotAssets.getByText('守护庭院的修士。', { exact: true }).waitFor()
  assert.equal(await shotAssets.getByRole('button', { name: /添加|编辑|移出/ }).count(), 0)
  await shotAssets.getByRole('button', { name: '查看图片 正面', exact: true }).click()
  const assetDetail = page.getByRole('dialog', { name: '图片详情' })
  await assetDetail.getByText('国风设定图', { exact: true }).waitFor()
  assert.equal(await assetDetail.getByRole('textbox').count(), 0)
  assert.equal(await assetDetail.getByRole('button', { name: /保存|生成|设为基准图/ }).count(), 0)
  await page.keyboard.press('Escape')
  await assetDetail.waitFor({ state: 'hidden' })
  const assetCategories = shotAssets.getByRole('group', { name: '资产类别' })
  await assetCategories.getByRole('button', { name: '场景', exact: true }).click()
  await shotAssets.getByText('山脚的旧庭院', { exact: true }).waitFor()
  await assetCategories.getByRole('button', { name: '道具', exact: true }).click()
  await shotAssets.getByText('青铜', { exact: true }).waitFor()
  const shotDirectory = page.getByRole('complementary', { name: '分镜目录' })
  await shotDirectory.getByRole('button', { name: /夜色/ }).click()
  await shotAssets.getByText('守夜人', { exact: true }).first().waitFor()
  await shotDirectory.getByRole('button', { name: /初入/ }).click()
  await videoTab.click()
  await page.locator('.storyboard-video-generation summary').click()
  await page.getByRole('combobox', { name: '画幅' }).click()
  await page.getByRole('option', { name: '9:16' }).click()
  const videoSeconds = page.locator('.image-generation-panel').getByRole('spinbutton', { name: '时长（秒）' })
  await videoSeconds.fill('8')
  await assetTab.click()
  await videoTab.click()
  assert.equal(await videoSeconds.inputValue(), '8', 'switching the right panel preserves video settings')
  await page.getByRole('button', { name: '编辑镜头', exact: true }).click()
  const cancelledRequest = page.waitForResponse((result) => result.url().endsWith('/prompt-drafts') && result.request().method() === 'POST')
  await page.getByRole('button', { name: 'AI 生成对白', exact: true }).click()
  await cancelledRequest
  await page.getByRole('button', { name: '取消编辑', exact: true }).click()
  await page.waitForTimeout(1400)
  assert.equal(promptDrafts.get('prompt-1').reads, 0, 'leaving the edit scope stops its polling')
  await page.getByRole('button', { name: '编辑镜头', exact: true }).click()
  await page.getByRole('textbox', { name: '对白', exact: true }).fill('我听见雨声。')
  await page.getByRole('textbox', { name: '声音与音效', exact: true }).fill('远处雨声。')
  const videoPrompt = page.getByRole('textbox', { name: '视频提示词', exact: true })
  const videoDraft = page.getByRole('button', { name: 'AI 生成视频提示词', exact: true })
  await videoSeconds.fill('3')
  assert.equal(await videoDraft.isDisabled(), true, 'invalid video duration disables only the video prompt draft')
  assert.equal(await page.getByRole('button', { name: 'AI 生成对白', exact: true }).isEnabled(), true)
  await videoSeconds.fill('8')
  await videoDraft.press('Enter')
  await videoPrompt.fill('人工调整的原文')
  await page.getByText(promptResults.VIDEO_PROMPT, { exact: true }).waitFor()
  assert.equal(await page.locator('.manga-assistant .assistant-toggle').getAttribute('aria-expanded'), 'false')
  assert.equal(await videoPrompt.inputValue(), '人工调整的原文', 'in-flight drafts preserve manual input')
  const draftRequest = promptDrafts.get('prompt-2').request
  assert.equal(draftRequest.chapterId, 5)
  assert.equal(draftRequest.shotId, 7)
  assert.deepEqual(draftRequest.shot, {
    title: shotFixture.title, sceneName: shotFixture.sceneName, shotType: shotFixture.shotType,
    cameraMovement: shotFixture.cameraMovement, durationSeconds: shotFixture.durationSeconds, content: shotFixture.content,
    dialogue: '我听见雨声。', soundEffect: '远处雨声。', videoPrompt: '已有视频描述', seconds: 8, aspectRatio: '9:16',
  })
  await page.getByRole('button', { name: '应用', exact: true }).click()
  assert.equal(await videoPrompt.inputValue(), promptResults.VIDEO_PROMPT)
  await page.getByRole('button', { name: 'AI 生成声音与音效', exact: true }).click()
  await page.getByRole('alert').filter({ hasText: '音效草稿生成失败' }).waitFor()
  await page.getByRole('textbox', { name: '对白', exact: true }).fill('')
  await page.getByRole('button', { name: 'AI 生成对白', exact: true }).click()
  await page.waitForFunction((value) => document.querySelector('textarea[aria-label="对白"]')?.value === value, promptResults.SHOT_DIALOGUE)
  await page.screenshot({ path: resolve(output, 'shot-prompt-draft.png'), fullPage: true })
  assert.equal(observed.savedShot, undefined, 'draft actions never save the shot')
  assert.equal(observed.videoRun, undefined, 'draft actions never start media generation')
  await page.getByRole('button', { name: '保存镜头', exact: true }).click()
  await page.getByRole('button', { name: '编辑镜头', exact: true }).waitFor()
  assert.equal(observed.savedShot.videoPrompt, promptResults.VIDEO_PROMPT)
  const videoRunResponse = page.waitForResponse((result) => result.url().endsWith('/creative-runs') && result.request().method() === 'POST')
  await page.getByRole('button', { name: '创建视频生成提案', exact: true }).click()
  await videoRunResponse
  assert.equal(observed.videoRun.operationType, 'GENERATE_SHOT_VIDEO')
  assert.deepEqual(JSON.parse(observed.videoRun.instruction), {
    shotId: 7, configId: 12, prompt: promptResults.VIDEO_PROMPT, seconds: 8, aspectRatio: '9:16',
  })

  await page.setViewportSize({ width: 420, height: 880 })
  await page.goto(`${origin}/test/fixtures/creative-process.html?view=shot-prompt-draft`)
  await page.getByRole('group', { name: '分镜工作区' }).getByRole('button', { name: '视频 / 资产', exact: true }).click()
  await assetTab.click()
  await shotAssets.getByText('守护庭院的修士。', { exact: true }).waitFor()
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth), true)

  await page.goto(`${origin}/test/fixtures/creative-process.html?view=image-prompt-draft`)
  const imagePrompt = page.getByRole('textbox', { name: '提示词', exact: true })
  await page.getByRole('button', { name: 'AI 生成提示词', exact: true }).click()
  await page.getByText(promptResults.IMAGE_PROMPT, { exact: true }).waitFor()
  assert.equal(await page.locator('.manga-assistant .assistant-toggle').getAttribute('aria-expanded'), 'false')
  assert.equal(await imagePrompt.inputValue(), '已有设定词')
  assert.deepEqual(promptDrafts.get('prompt-5').request.image, {
    visualKind: 'FRONT', prompt: '已有设定词', negativePrompt: '', referenceVisualIds: [22], width: 1536, height: 1024,
  })
  await page.getByRole('button', { name: '应用', exact: true }).click()
  assert.equal(await imagePrompt.inputValue(), promptResults.IMAGE_PROMPT)
  await page.getByRole('button', { name: 'AI 生成负面提示词', exact: true }).click()
  await page.waitForFunction((value) => [...document.querySelectorAll('textarea')].some((input) => input.value === value),
    promptResults.IMAGE_NEGATIVE_PROMPT)
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth), true)
  await page.screenshot({ path: resolve(output, 'asset-prompt-draft-mobile.png'), fullPage: true })
  assert.deepEqual(errors, [])
  console.log('Browser checks passed: streaming, tool results, history replay, chat avatars, long messages, asset task approval, repair confirmation, and field prompt drafts')
  console.log(`Screenshots: ${output}`)
} finally {
  await browser.close(); await vite.close()
  api.closeAllConnections(); await new Promise((done) => api.close(done))
}
