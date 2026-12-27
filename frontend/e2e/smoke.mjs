// Read-only smoke test for the local, seeded Nginx endpoint. No real user profile.
import { chromium } from 'playwright-core'
import assert from 'node:assert/strict'
import { mkdir } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'

const origin = 'http://127.0.0.1:28081'
const dir = fileURLToPath(new URL('../../exports/e2e/', import.meta.url))
await mkdir(dir, { recursive: true })
const browser = await chromium.launch({
  ...(process.platform === 'darwin' ? { channel: 'chrome' } : {}),
  args: ['--enable-unsafe-swiftshader'],
})
try {
  const page = await browser.newPage({ viewport: { width: 1600, height: 1000 }, locale: 'zh-CN', serviceWorkers: 'block' })
  page.setDefaultTimeout(20000)
  const errors = []
  page.on('pageerror', err => errors.push(err.message))
  page.on('response', res => {
    if (res.url().startsWith(origin + '/api/') && res.status() >= 400) {
      errors.push(res.status() + ' ' + new URL(res.url()).pathname)
    }
  })
  // External tiles and web fonts are not part of the test contract.
  await page.route('**/*', route => {
    const req = route.request()
    return req.method() === 'GET' && new URL(req.url()).origin === origin
      ? route.continue() : route.abort()
  })
  const responseFor = path => page.waitForResponse(res => new URL(res.url()).pathname === '/api/v1/' + path)
  async function checkPort(code, action) {
    const [sea, land] = await Promise.all([
      responseFor('ports/' + code + '/playback'),
      responseFor('ports/' + code + '/land/playback'),
      action(),
    ])
    for (const res of [sea, land]) {
      assert.equal(res.status(), 200)
      const payload = await res.json()
      assert.equal(payload.code, 'OK')
      assert.equal(payload.data.portCode, code)
      assert.equal(payload.data.frames.length, 3)
      for (const frame of payload.data.frames) {
        assert.ok(res === sea ? frame.points.length : frame.hubs.length && frame.corridors.length)
      }
    }
    await page.locator('.frame-idx').filter({ hasText: /帧 [123]\/3/ }).waitFor()
    console.log('OK sea + land + timeline', code)
  }
  try {
    await checkPort('USLAX', () => page.goto(origin + '/playback?port=USLAX&start=2024-07-01T12:00:00Z&end=2024-07-01T12:15:00Z&bucketSeconds=300', {waitUntil:'domcontentloaded'}))
    await page.getByRole('button', {name:'暂停', exact:true}).click()
    const slider = page.getByLabel('回放时间轴')
    await slider.press('Home')
    await page.getByLabel('下一时间桶').click()
    await page.locator('.frame-idx').filter({hasText:'帧 2/3'}).waitFor()
    assert.equal(await slider.inputValue(), '500')
    for (const code of ['USNYC','USHOU']) {
      await page.getByTitle('切换目标港口').click()
      await checkPort(code, () => page.getByRole('menu').getByRole('button').filter({hasText:code}).click())
    }
    const [response] = await Promise.all([
      responseFor('analytics/overview'),
      page.locator('nav a[href="/analytics"]').click(),
    ])
    const ports = (await response.json()).data.ports
    assert.deepEqual(ports.map(p=>p.portCode).sort(), ['USHOU','USLAX','USNYC'])
    for (const port of ports) {
      const card = page.locator('button.port-slot').filter({hasText:port.portCode})
      await card.waitFor()
      assert.equal(await card.locator('.index-val').innerText(),port.avgCongestionIndex.toFixed(1))
    }
    // The overview arrives before the secondary queries and chart animations.
    await page.locator('.sealand-card .sl-pill').nth(2).waitFor()
    await page.getByLabel('开始日期').fill('2024-07-01')
    await page.getByLabel('结束日期').fill('2024-07-01')
    const [detail] = await Promise.all([
      responseFor('analytics/ports/USLAX/sea-land'),
      page.getByRole('button', {name:'更新统计'}).click(),
    ])
    assert.equal((await detail.json()).data.series.length, 1)
    await page.getByText('仅有一天数据，按港口对比').waitFor()
    await page.getByText('样本或变化不足，无法估算滞后相关').waitFor()
    await page.getByRole('button', {name:'船型占比',exact:true}).click()
    await page.locator('.charts-grid canvas').nth(1).waitFor()
    await page.locator('.sealand-chart canvas').first().waitFor()
    await page.locator('.data-table tbody tr td:nth-child(2)').first().waitFor()
    await page.mouse.move(0,0)
    await page.waitForLoadState('networkidle')
    // ECharts draws via requestAnimationFrame, independently of browser CSS animations.
    await page.waitForTimeout(1000)
    assert.deepEqual(errors, [])
    await page.screenshot({path:dir+'analytics.png',animations:'disabled'})
    console.log('PASS playback controls, port switch and three analytics cards')
  } catch (error) {
    await page.screenshot({path:dir+'failure.png',timeout:5000}).catch(()=>{})
    console.error('Browser errors:', errors)
    throw error
  }
} finally {
  await browser.close()
}
