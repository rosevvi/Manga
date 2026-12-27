import assert from 'node:assert/strict'
import http from 'node:http'
import { mkdir } from 'node:fs/promises'
import { resolve } from 'node:path'
import { createServer } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import { chromium } from 'playwright-core'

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
const assistantConversation = { id: 1, conversationId: 'approval-mode-chat', projectId: 1, title: '项目创作' }
const chapterFixture = { id: 5, title: '初入', chapterNumber: 1, revision: 2, sourceType: 'MANUAL',
  rawContent: '庭院里的灯火亮了。\n有人推开了院门。', synopsis: '主角回到庭院。' }
const nextChapterFixture = { id: 6, title: '夜色', chapterNumber: 2, synopsis: '夜幕降临。' }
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
    visuals: [{ id: 21, visualKind: 'FRONT', displayName: '正面', prompt: '国风设定图' }] },
  { id: 12, assetKind: 'SCENE', fields: { displayName: '庭院', locationDescription: '山脚的旧庭院' }, visuals: [] },
  { id: 13, assetKind: 'PROP', fields: { displayName: '古剑', materialDescription: '青铜' }, visuals: [] },
]

const api = http.createServer(async (req, res) => {
  res.setHeader('Access-Control-Allow-Origin', '*')
  res.setHeader('Access-Control-Allow-Headers', 'Authorization,Content-Type')
  res.setHeader('Access-Control-Allow-Methods', 'GET,POST,PUT,OPTIONS')
  if (req.method === 'OPTIONS') { res.writeHead(204); res.end(); return }
  const url = new URL(req.url, 'http://fixture')
  if (url.pathname.endsWith('/projects/1/studio/story-overview')) {
    response(res, { overview: null, coverage: '', completedChapters: 0, totalChapters: 0,
      revision: 0, editedFields: [], processing: false, editable: true }); return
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
    response(res, { runId: 'asset-extraction', status: 'FAILED' }); return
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
  if (url.pathname.endsWith('/creative-runs') && req.method === 'POST') {
    let body = ''
    for await (const chunk of req) body += chunk
    const request = JSON.parse(body)
    if (request.operationType === 'ASSISTANT_CHAT') {
      assistantRequests.push(request)
      response(res, { runId: 'approval-mode-run', conversationId: assistantConversation.conversationId,
        projectId: request.projectId, status: 'COMPLETED' }); return
    }
    res.writeHead(400); res.end(); return
  }
  if (url.pathname.endsWith('/creative-runs') && url.searchParams.get('projectId') === '1') {
    response(res, { items: [{ id: 1, runId: 'stream-run', operationType: 'EXTRACT_CHAPTER_ASSETS', status: 'ACTIVE', createdAt: at }] }); return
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
  const projectTaskList = page.getByRole('region', { name: '项目任务' })
  const projectTaskRow = projectTaskList.getByRole('button', { name: /识别章节资产/ })
  await projectTaskRow.waitFor({ timeout: 5000 })
  await projectTaskRow.click()
  const taskTurn = page.getByRole('article', { name: '项目管理助手' })
  await taskTurn.getByRole('button', { name: '停止', exact: true }).waitFor()
  const taskThought = taskTurn.getByRole('button', { name: /思考/ })
  await taskThought.waitFor()
  assert.equal(await taskThought.getAttribute('aria-expanded'), 'true')
  await taskTurn.getByRole('button', { name: /读取章节「初入」/ }).waitFor()
  assert.equal(await taskThought.getAttribute('aria-expanded'), 'false')
  await page.getByRole('button', { name: '返回项目任务' }).click()
  await projectTaskList.getByRole('button', { name: /识别章节资产/ }).waitFor({ timeout: 5000 })

  await page.getByRole('button', { name: '在庭院故事新建会话' }).click()
  const approvalMode = page.getByRole('combobox', { name: '审批方式' })
  await approvalMode.getByText('完全访问权限', { exact: true }).waitFor()
  async function sendAssistantRequest(text) {
    const accepted = page.waitForResponse((result) => result.url().endsWith('/creative-runs') && result.request().method() === 'POST')
    await page.getByRole('textbox', { name: '创作需求' }).fill(text)
    await page.getByRole('button', { name: '发送', exact: true }).click()
    await accepted
  }
  await sendAssistantRequest('画一张角色图')
  await approvalMode.getByText('完全访问权限', { exact: true }).waitFor()
  assert.equal(assistantRequests[0].autoApplyChanges, true)
  assert.equal(assistantRequests[0].autoApproveRiskyChanges, true)
  await approvalMode.click()
  await page.getByRole('option', { name: /请求批准/ }).click()
  await sendAssistantRequest('再画一张角色图，先确认')
  assert.equal(assistantRequests[1].autoApplyChanges, false)
  assert.equal(assistantRequests[1].autoApproveRiskyChanges, false)
  await approvalMode.getByText('完全访问权限', { exact: true }).waitFor()

  await page.goto(`${origin}/test/fixtures/creative-process.html?view=script-chapter`)
  const chapterOverview = page.getByRole('region', { name: '章节剧本' })
  const restartExtraction = chapterOverview.getByRole('button', { name: '重新识别', exact: true })
  await restartExtraction.waitFor()
  assert.equal(observed.renderCount, 0)
  assert.equal(await restartExtraction.isDisabled(), true)
  await chapterOverview.getByText('编剧模型 B').waitFor()
  await chapterOverview.getByText(/已等待 \d+:\d+/).waitFor()
  production.writing = { status: 'FAILED', error: '模型暂时不可用' }
  await chapterOverview.getByText('模型暂时不可用').waitFor()
  await page.getByRole('button', { name: '重试失败阶段' }).click()
  await chapterOverview.getByText('等待中').waitFor()
  Object.assign(production, { script: chapterScript, editionNumber: 1, mode: 'OPTIMIZED', writing: completeStage, ready: true, scriptCurrent: true })
  await page.getByText('风卷起地上的落叶。', { exact: true }).waitFor()
  assert.equal(observed.renderCount, 1)
  assert.equal(observed.lastChange.expectedVersion, 1)
  const historyButton = chapterOverview.getByRole('button', { name: '历史稿' })
  assert.equal(await historyButton.count(), 0)
  await chapterOverview.getByText('v1', { exact: true }).waitFor()
  assert.equal(await restartExtraction.isEnabled(), true)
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
  await page.getByText('暂无分镜', { exact: true }).waitFor()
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
  await model.click()
  await page.getByRole('option', { name: /图像模型 B/ }).click()
  await page.getByText(/1024.*1024/).first().waitFor()
  await page.getByRole('button', { name: '完整原文' }).click()
  assert.equal(await page.locator('textarea').first().inputValue(), '已有设定词')
  assert.equal(await page.getByRole('button', { name: 'AI 生成提示词' }).count(), 0)
  await page.locator('textarea').first().fill('清虚道长，灰发束冠，青色长袍。')
  assert.equal(await page.locator('textarea').first().inputValue(), '清虚道长，灰发束冠，青色长袍。')
  await page.setViewportSize({ width: 390, height: 844 })
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth), true)
  await page.screenshot({ path: resolve(output, 'asset-prompt-mobile.png'), fullPage: true })
  assert.deepEqual(errors, [])
  console.log('Browser checks passed for chat, tasks, script rendering, assets, image models and the empty workspace tab.')
  console.log(`Screenshots: ${output}`)
} catch (error) {
  console.error('浏览器运行异常', errors, (await page.locator('body').innerText()).slice(0, 650))
  throw error
} finally {
  await browser.close(); await vite.close()
  api.closeAllConnections(); await new Promise((done) => api.close(done))
}
