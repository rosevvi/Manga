import assert from 'node:assert/strict'
import { resolve } from 'node:path'

async function assertButtonInDialog(page, submit) {
  const box = await submit.boundingBox()
  const dialog = await page.getByRole('dialog').boundingBox()
  assert(box.y + box.height <= dialog.y + dialog.height)
}

const beats = [
  { id: 'b1', joinPrevious: false, title: '门外试探', durationSeconds: 12, purpose: '让观众意识到道长对院中来客有所防备。', summary: '风卷起阶前的落叶。道长隔着院门，向无人应答的院内轻唤。',
    carryOver: '开场，深夜的庭院。', blockIds: ['a', 'b'], assets: [
      { assetId: 11, variantId: 31, kind: 'CHARACTER', name: '清虚道长', stateName: '常态' },
      { assetId: 12, kind: 'SCENE', name: '庭院' }] },
  { id: 'b2', joinPrevious: true, title: '推门入院', durationSeconds: 10, purpose: '揭示院中无人。', summary: '道长缓慢推开院门。',
    carryOver: '门内无人回答。', blockIds: ['c'], assets: [] },
]
const images = [
  { artifactId: 1, assetId: 11, variantId: 32, name: '蒙面态', url: '/assets/winds-realm.png' },
  { artifactId: 2, assetId: 11, variantId: 31, name: '清虚道长 · 常态', url: '/assets/art-styles/anime_cn.jpg' },
  { artifactId: 3, assetId: 12, name: '庭院', url: '/assets/art-styles/cg.jpg' },
]
const plan = { chapterSummary: '道长在庭院遇到怪事。', scenes: [
  { title: '夜归', realityMode: 'PHYSICAL', timeAndWeather: '深夜微风', coreConflict: '夜色阻碍视野。',
    emotionalArc: '迟疑到惊觉', exclusions: ['无日光'], beats: beats.slice(0, 1) },
  { title: '院内', realityMode: 'PHYSICAL', timeAndWeather: '深夜微风', coreConflict: '四下无人。',
    emotionalArc: '紧张', exclusions: [], beats: beats.slice(1) },
] }
const script = {
  beatIds: ['b1'], durationSeconds: 13, artifactIds: [3, 2], endState: '清虚道长面朝院门，右手停在门环前，院内一片寂静。',
  script: '古风水墨，13 秒，16:9。无字幕，无配乐。\n\n镜头01｜0.0–5.0s｜落叶\n沿 @图片1 庭院的青石阶缓缓上移。雨水在石阶低洼处凝成浅浅一层，几片枯叶从画面左侧掠过，最后停在一双布鞋前。\n音效为树叶簌簌，远处风铃轻响。\n\n镜头02｜5.0–13.0s｜轻唤\n镜头越过 @图片2 清虚道长的右肩，停在院门的铜环上。他抬手欲叩，指节在门环前稍停。\n对白为清虚道长压低声音问“有人吗？”随后只剩风声。',
}
const board = { version: 0, editable: true, ready: true, productionMode: 'OPTIMIZED', editionNumber: 1, scripts: [], images: [], completed: 0, total: 0 }
const requests = []
export async function boardResponse(req, url, source, completed) {
  if (url.pathname.endsWith('/6')) return { ...board, stale: true }
  if (req.method === 'GET') return { ...board, source }
  let text = ''
  for await (const chunk of req) text += chunk
  const body = JSON.parse(text)
  requests.push(body)
  board.version++
  if (url.pathname.endsWith('/plan')) {
    if (req.method === 'POST') {
      Object.assign(board, { planning: { ...completed, model: '分镜模型' }, plan, images })
      return { ...board, source, planning: { ...board.planning, status: 'RUNNING', finishedAt: null }, plan: null }
    }
    board.plan = body.plan
  } else if (url.pathname.endsWith('/script')) {
    board.scripts[0] = body.script
    board.images = images.map(item => item.artifactId === 3 ? { ...item, artifactId: 9 } : item)
  } else if (body.groups[0].beatIds.length === 2) {
    Object.assign(board, { directing: { ...completed, model: '导演模型' }, total: 1, completed: 1, scripts: [
      { ...body.groups[0], durationSeconds: 23, script: '镜头01｜0–13s｜问话\n镜头02｜13–23s｜推门', endState: '院中无人。' },
    ] })
  } else if (body.groups.length === 2 && !board.scripts.length) {
    Object.assign(board, { directing: { status: 'FAILED', error: '第二段制作中断' }, total: 2, completed: 1, scripts: [script] })
  } else {
    const current = body.groups[0].beatIds[0] === 'b1' ? { ...script, artifactIds: body.groups[0].artifactIds, script: script.script.replace(/@图片./g, '') } : script
    Object.assign(board, { directing: { ...completed, model: '导演模型' }, total: 1, completed: 1, scripts: [current,
      { beatIds: ['b2'], durationSeconds: 10, artifactIds: [], script: '镜头01｜0–10s｜推门\n木门缓缓推开。', endState: '院中无人。' }] })
  }
  return { ...board, source }
}

export async function checkStoryboard(page, output) {
  const studio = page.getByRole('region', { name: '分镜工作台' })
  const button = name => page.getByRole('button', { name, exact: true })
  await studio.getByText('风卷起地上的落叶。').waitFor()
  await page.screenshot({ path: resolve(output, 'storyboard-start.png'), fullPage: true, animations: 'disabled' })
  const chapterList = studio.getByRole('complementary', { name: '分镜章节' })
  await chapterList.getByText('2 章').waitFor()
  assert.equal(await chapterList.getByText('尚未解析').count(), 0)
  await chapterList.getByRole('button', { name: '开始分镜' }).click()
  await page.getByRole('textbox', { name: /分镜要求/ }).fill('保留试探的停顿。')
  await button('确认分镜').click()
  await studio.getByText(/已等待/).waitFor()
  await button('编辑分镜').click()
  assert.equal(requests[0].feedback, '保留试探的停顿。')
  await page.getByRole('spinbutton', { name: '时长（秒）' }).fill('13')
  const location = page.getByRole('dialog').getByRole('button', { name: '庭院', exact: true })
  await location.waitFor()
  assert.equal(await location.getAttribute('aria-pressed'), 'true')
  await location.click()
  assert.equal(await location.getAttribute('aria-pressed'), 'false')
  await location.click()
  await button('保存分镜').click()
  await studio.getByText(/2 场 · 2 段 · 23 秒/).waitFor()
  assert.equal(requests[1].expectedVersion, 1)
  assert.deepEqual(requests[1].plan.scenes[0].beats[0].blockIds, ['a', 'b'])
  await button('整章导演 · 2 段').click()
  const seconds = page.getByRole('spinbutton', { name: /单条时长上限/ })
  await page.getByText('将生成 1 条导演脚本').waitFor()
  await button('逐段生成').click()
  await page.getByText('将生成 2 条导演脚本').waitFor()
  await button('并入上一条').click()
  await page.getByText('跨场 · 夜归 → 院内').waitFor()
  assert.equal(await button('手动合并').getAttribute('aria-pressed'), 'true')
  await button('在此拆分').click()
  await page.getByText('将生成 2 条导演脚本').waitFor()
  await button('智能分组').click()
  await seconds.fill('12')
  assert.equal(await button('生成导演脚本').isDisabled(), true)
  await seconds.fill('15')
  const limit = page.getByRole('spinbutton', { name: /单条参考图上限/ })
  await limit.fill('1')
  assert.equal(await button('蒙面态').count(), 0)
  await button('庭院').click()
  assert.equal(await button('清虚道长 · 常态').isDisabled(), true)
  await limit.fill('2')
  await button('清虚道长 · 常态').click()
  await page.screenshot({ path: resolve(output, 'storyboard-references.png'), animations: 'disabled' })
  await page.setViewportSize({ width: 390, height: 844 })
  await page.screenshot({ path: resolve(output, 'storyboard-references-mobile.png'), animations: 'disabled' })
  assert(await page.getByRole('dialog').evaluate(node => node.scrollWidth <= node.clientWidth))
  await assertButtonInDialog(page, button('生成导演脚本'))
  await page.setViewportSize({ width: 1440, height: 1000 })
  await button('生成导演脚本').click()
  await studio.getByText('第二段制作中断').waitFor()
  assert.deepEqual(requests[2].groups, [{ beatIds: ['b1'], artifactIds: [3, 2] }, { beatIds: ['b2'], artifactIds: [] }])
  assert.equal(requests[2].maxSeconds, 15)
  assert.equal(requests[2].referenceLimit, 2)
  await button('继续导演 · 1 段').click()
  await button('生成导演脚本').click()
  await button('编辑脚本').waitFor()
  assert.deepEqual(requests[3].groups, [{ beatIds: ['b2'], artifactIds: [] }])
  await studio.getByText(/已覆盖 2\/2 段/).waitFor()
  await studio.getByText(/木门缓缓推开/).waitFor()
  await studio.getByRole('button', { name: /门外试探/ }).click()
  await studio.getByText(/沿 @图片1 庭院/).waitFor()
  await page.screenshot({ path: resolve(output, 'storyboard.png'), fullPage: true })
  await page.evaluate(() => {
    Object.defineProperty(navigator, 'clipboard', { value: { writeText: async value => { window.copiedScript = value } } })
  })
  await studio.getByRole('button', { name: '复制', exact: true }).click()
  assert.equal(await page.evaluate(() => window.copiedScript), script.script)
  await page.setViewportSize({ width: 390, height: 844 })
  await page.screenshot({ path: resolve(output, 'storyboard-mobile.png'), fullPage: true })
  assert(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth))
  await page.setViewportSize({ width: 1440, height: 1000 })
  await studio.getByRole('button', { name: /@图片1/ }).click()
  await page.getByRole('dialog', { name: '庭院' }).waitFor()
  await page.keyboard.press('Escape')
  await button('编辑脚本').click()
  await page.getByRole('textbox', { name: /脚本正文/ }).fill(script.script + '\n门后传来脚步声。')
  await button('保存脚本').click()
  await studio.getByText(/门后传来脚步声/).waitFor()
  await studio.getByText('参考图已更换', { exact: false }).waitFor()
  assert.equal(requests[4].script.endState, script.endState)
  await button('重做本段').click()
  assert.equal(await button('庭院').getAttribute('aria-pressed'), 'false')
  assert.equal(await button('清虚道长 · 常态').getAttribute('aria-pressed'), 'true')
  await button('清空选图').click()
  await button('生成导演脚本').click()
  await studio.getByText(/门后传来脚步声/).waitFor({ state: 'hidden' })
  assert.deepEqual(requests[5].groups, [{ beatIds: ['b1'], artifactIds: [] }])
  await button('重做本段').click()
  await button('手动合并').click()
  await page.getByText('2 段 · 共 23 秒').waitFor()
  await seconds.fill('20')
  assert.equal(await button('生成导演脚本').isDisabled(), true)
  await seconds.fill('23')
  await page.screenshot({ path: resolve(output, 'storyboard-combine.png'), animations: 'disabled' })
  await button('生成导演脚本').click()
  await studio.getByText('合并脚本 · 2 段 · 23 秒').waitFor()
  assert.deepEqual(requests[6].groups, [{ beatIds: ['b1', 'b2'], artifactIds: [] }])
  await studio.getByRole('button', { name: /推门入院/ }).click()
  await studio.getByText('推门入院', { exact: true }).last().waitFor()
  await button('重做本组').waitFor()
  await studio.getByText('夜归 · 门外试探 → 院内 · 推门入院').waitFor()
  await page.screenshot({ path: resolve(output, 'storyboard-combined.png'), animations: 'disabled' })
  await page.setViewportSize({ width: 390, height: 844 })
  await page.getByRole('combobox', { name: '选择剧情段' }).click()
  await page.getByRole('option', { name: /门外试探/ }).click()
  await studio.getByText(/镜头02｜13–23s/).waitFor()
  await page.getByRole('combobox', { name: '分镜章节' }).click()
  await page.getByRole('option', { name: '夜色' }).click()
  await studio.getByText(/制作稿已变更/).waitFor()
  assert.equal(await button('编辑分镜').isDisabled(), true)
  assert.equal(await button('重做本组').isDisabled(), true)
  await page.setViewportSize({ width: 1440, height: 1000 })
}
