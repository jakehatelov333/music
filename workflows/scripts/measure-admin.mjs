import { createRequire } from 'node:module'
import { mkdir, writeFile } from 'node:fs/promises'
import { resolve } from 'node:path'
import { execFileSync } from 'node:child_process'
import { performance } from 'node:perf_hooks'

const [baseUrl, outputDirectory, servicePid = '0'] = process.argv.slice(2)
if (!outputDirectory || !Number.isInteger(Number(servicePid)) || Number(servicePid) < 1) {
  throw Error('Expected local URL, new output directory and service PID')
}
const base = new URL(baseUrl)
if (!['localhost', '127.0.0.1'].includes(base.hostname) || base.protocol !== 'http:') throw Error('Local HTTP only')
const navigationSettleMs = Number(process.env.ADMIN_NAVIGATION_SETTLE_MS || '0')
if (!Number.isFinite(navigationSettleMs) || navigationSettleMs < 0 || navigationSettleMs > 60000) throw Error('Invalid navigation settle time')
const output = resolve(outputDirectory)
await mkdir(output)
const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_MODULE_PATH || 'playwright')
const profile = resolve(output, 'chrome-profile')
const browserChoice = process.env.ADMIN_BROWSER_EXECUTABLE ? { executablePath: process.env.ADMIN_BROWSER_EXECUTABLE } : { channel: 'chrome' }
const context = await chromium.launchPersistentContext(profile, { ...browserChoice, headless: true, viewport: { width: 1440, height: 1000 }, locale: 'zh-CN', args: ['--no-first-run', '--disable-background-networking'] })
const page = context.pages()[0]
const errors = [], requests = [], phases = [], unknownApis = [], externalResources = []
const expires = Math.floor(Date.now() / 1000) + 3600
// 只供被拦截的前端合成场景使用；不向真实后端发送该值或任何写请求。
const token = [Buffer.from('{"alg":"none","typ":"JWT"}').toString('base64url'), Buffer.from(JSON.stringify({ exp: expires, claims: { role: 'ROLE_ADMIN', username: 'benchmark' } })).toString('base64url'), 'fixture-only'].join('.')
const cover = 'data:image/svg+xml,' + encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="72" height="72"><rect width="72" height="72" fill="#90a4ae"/></svg>')
const songs = Array.from({ length: 10 }, (_, index) => ({ songId: index + 1, songName: '测试歌曲' + (index + 1), artistId: 1, artistName: '测试歌手', artists: [{ artistId: 1, artistName: '测试歌手' }], album: '测试专辑', albumId: 1, coverUrl: cover, audioUrl: '', style: '华语流行', duration: 180, releaseTime: '2026-01-01', lyricStatus: 0 }))
await context.route('**/*', async route => {
  const request = route.request(), url = new URL(request.url())
  const isApi = url.origin === 'http://localhost:8080' || url.pathname.startsWith('/api/')
  if (!isApi) {
    if (url.origin === base.origin || ['data:', 'blob:'].includes(url.protocol)) return route.continue()
    externalResources.push({ url: url.origin + url.pathname, type: request.resourceType() })
    if (request.resourceType() === 'script') return route.fulfill({ status: 200, contentType: 'application/javascript', body: '' })
    const names = (url.searchParams.get('icons') || '').split(',').filter(Boolean)
    return route.fulfill({ status: 200, json: { prefix: url.pathname.split('/')[1]?.replace('.json', ''), icons: Object.fromEntries(names.map(name => [name, { body: '<path d="M4 4h16v16H4z"/>' }])), width: 24, height: 24 } })
  }
  const path = url.pathname.replace(/^\/api/, '')
  requests.push({ path, method: request.method() })
  let data
  if (path === '/admin/login') data = token
  else if (path === '/admin/getAllUsersCount') data = 42
  else if (path === '/admin/getAllArtistsCount') data = url.search ? 8 : 48
  else if (path === '/admin/getAllSongsCount') data = url.search ? 54 : 542
  else if (path === '/admin/getAllPlaylistsCount') data = 8
  else if (path === '/admin/getAllAlbumsCount') data = 14
  else if (path === '/admin/getAllArtistNames') data = [{ artistId: 1, artistName: '测试歌手' }]
  else if (path === '/admin/getAllSongsByArtist') data = { items: songs, total: 10 }
  else if (path === '/admin/song/lyrics/running') data = null
  else { unknownApis.push({ path, method: request.method() }); return route.fulfill({ status: 500, json: { code: 1, message: 'Unconfigured measurement fixture' } }) }
  await route.fulfill({ status: 200, json: { code: 0, message: 'ok', data } })
})
page.on('pageerror', error => errors.push(error.stack || error.message))
page.on('console', message => { if (message.type() === 'error' || message.text().includes('Failed to resolve')) errors.push(message.text()) })
const cdp = await context.newCDPSession(page)
await cdp.send('Performance.enable')
function processMemory() {
  const profile64 = Buffer.from(profile).toString('base64')
  const script = "$ErrorActionPreference='Stop'; $profilePath=[Text.Encoding]::UTF8.GetString([Convert]::FromBase64String('" + profile64 + "')); $all=@(Get-CimInstance Win32_Process); $roots=@($all | Where-Object { $_.Name -eq 'chrome.exe' -and $_.CommandLine -and $_.CommandLine.Contains($profilePath) }); $ids=[Collections.Generic.HashSet[int]]::new(); foreach($p in $roots){[void]$ids.Add([int]$p.ProcessId)}; do {$added=$false; foreach($p in $all){if($ids.Contains([int]$p.ParentProcessId) -and $ids.Add([int]$p.ProcessId)){$added=$true}}}while($added); $browser=@($ids | ForEach-Object { Get-Process -Id $_ -ErrorAction SilentlyContinue }); $server=Get-Process -Id " + Number(servicePid) + " -ErrorAction SilentlyContinue; [pscustomobject]@{ BrowserProcesses=$browser.Count; BrowserPrivateMiB=[math]::Round(($browser.PrivateMemorySize64 | Measure-Object -Sum).Sum/1MB,2); BrowserWorkingSetMiB=[math]::Round(($browser.WorkingSet64 | Measure-Object -Sum).Sum/1MB,2); ServicePrivateMiB=$(if($server){[math]::Round($server.PrivateMemorySize64/1MB,2)}else{$null}); ServiceWorkingSetMiB=$(if($server){[math]::Round($server.WorkingSet64/1MB,2)}else{$null}) } | ConvertTo-Json -Compress"
  return JSON.parse(execFileSync(process.env.PROBE_POWERSHELL_PATH || 'powershell.exe', ['-NoProfile', '-Command', script], { encoding: 'utf8', windowsHide: true }).trim())
}
async function measure(name, navigationMs) {
  await page.waitForTimeout(2500)
  const before = Object.fromEntries((await cdp.send('Performance.getMetrics')).metrics.map(item => [item.name, item.value]))
  await cdp.send('HeapProfiler.collectGarbage')
  const after = Object.fromEntries((await cdp.send('Performance.getMetrics')).metrics.map(item => [item.name, item.value]))
  const dom = await cdp.send('Memory.getDOMCounters')
  const resource = await page.evaluate(() => performance.getEntriesByType('resource').reduce((sum, item) => ({ scriptBytes: sum.scriptBytes + (item.initiatorType === 'script' ? item.decodedBodySize : 0), cssBytes: sum.cssBytes + (item.name.split('?')[0].endsWith('.css') ? item.decodedBodySize : 0) }), { scriptBytes: 0, cssBytes: 0 }))
  phases.push({ name, navigationMs, jsUsedBeforeGcMiB: before.JSHeapUsedSize / 1048576, jsRetainedMiB: after.JSHeapUsedSize / 1048576, jsCommittedMiB: after.JSHeapTotalSize / 1048576, dom, resource, memory: processMemory() })
}
try {
  let started = performance.now()
  await page.goto(baseUrl + '/#/login', { waitUntil: 'networkidle' })
  await page.getByPlaceholder('用户名').waitFor()
  await measure('login', performance.now() - started)
  await page.screenshot({ path: resolve(output, 'login.png'), fullPage: true })
  await page.getByPlaceholder('用户名').fill('benchmark')
  await page.getByPlaceholder('密码', { exact: true }).fill('Benchmark123!')
  started = performance.now()
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await page.getByRole('heading', { name: '数据概览', exact: true }).waitFor()
  await page.locator('canvas, [_echarts_instance_]').first().waitFor()
  await measure('welcome', performance.now() - started)
  await page.screenshot({ path: resolve(output, 'welcome.png'), fullPage: true })
  started = performance.now()
  await page.goto(baseUrl + '/#/song/index', { waitUntil: 'networkidle' })
  await page.getByText('测试歌曲1', { exact: true }).waitFor()
  await measure('songs', performance.now() - started)
  await page.screenshot({ path: resolve(output, 'songs.png'), fullPage: true })
  for (let index = 0; index < 6; index++) {
    await page.goto(baseUrl + '/#/welcome')
    await page.getByRole('heading', { name: '数据概览', exact: true }).waitFor()
    if (navigationSettleMs) await page.waitForTimeout(navigationSettleMs)
    await page.goto(baseUrl + '/#/song/index')
    await page.getByText('测试歌曲1', { exact: true }).waitFor()
    if (navigationSettleMs) await page.waitForTimeout(navigationSettleMs)
  }
  await measure('after-6-roundtrips', null)
  const report = { baseUrl, fixture: true, navigationSettleMs, method: 'Same Chrome viewport; idle 2.5s; JS used before GC and retained after explicit GC; Windows owned Chrome tree and service snapshots', browserVersion: context.browser()?.version(), phases, errors, unknownApis, externalResources, apiRequests: requests.length }
  await writeFile(resolve(output, 'report.json'), JSON.stringify(report, null, 2))
  console.log(JSON.stringify(report, null, 2))
  if (errors.length || unknownApis.length) process.exitCode = 1
} catch (error) {
  await page.screenshot({ path: resolve(output, 'failure.png'), fullPage: true }).catch(() => {})
  await writeFile(resolve(output, 'failure.json'), JSON.stringify({ message: error.message, url: page.url(), body: await page.locator('body').innerText(), phases, errors, unknownApis, requests }, null, 2))
  throw error
} finally { await context.close() }
