import { setTimeout as delay } from 'node:timers/promises'
import { writeFile } from 'node:fs/promises'
import { createHash } from 'node:crypto'
import { performance } from 'node:perf_hooks'

const [baseUrl, outputFile, countArg = '1200', rateArg = '40'] = process.argv.slice(2)
const base = new URL(baseUrl)
if (!['127.0.0.1', 'localhost'].includes(base.hostname) || base.protocol !== 'http:') {
  throw new Error('Only a local HTTP backend can be measured')
}
const count = Number(countArg)
const rate = Number(rateArg)
if (!outputFile || !Number.isInteger(count) || count < 1 || count > 10000 || !(rate > 0 && rate <= 100)) {
  throw new Error('Expected URL, output JSON, request count 1..10000 and rate 1..100')
}
// 只有现有只读接口；POST /song/getAllSongs 是分页查询，不产生播放记录。
const workloads = [
  { name: 'library-1', path: '/song/getAllSongs', body: { pageNum: 1, pageSize: 20 } },
  { name: 'library-2', path: '/song/getAllSongs', body: { pageNum: 2, pageSize: 20 } },
  { name: 'library-3', path: '/song/getAllSongs', body: { pageNum: 3, pageSize: 20 } },
  { name: 'search', path: '/search?keyword=a&limit=10' },
  { name: 'banner', path: '/banner/getBannerList' }
]
const samples = []
const failures = []
const hashes = new Map()
async function request(workload, record) {
  const started = performance.now()
  try {
    const response = await fetch(new URL(workload.path, base), {
      method: workload.body ? 'POST' : 'GET',
      headers: workload.body ? { 'Content-Type': 'application/json' } : {},
      body: workload.body ? JSON.stringify(workload.body) : undefined,
      signal: AbortSignal.timeout(10000)
    })
    const bytes = new Uint8Array(await response.arrayBuffer())
    const json = JSON.parse(new TextDecoder().decode(bytes))
    if (!response.ok || json.code !== 0) throw new Error(`HTTP ${response.status}, code ${json.code}`)
    if (workload.body && (!Array.isArray(json.data?.items) || json.data.items.length !== 20)) {
      throw new Error('Expected a nonempty 20-song library page')
    }
    if (!hashes.has(workload.name)) {
      hashes.set(workload.name, createHash('sha256').update(bytes).digest('hex'))
    }
    if (record) samples.push({ workload: workload.name, milliseconds: performance.now() - started, bytes: bytes.length })
  } catch (error) {
    failures.push({ workload: workload.name, message: error.message })
  }
}
// 在计时负载前预热每条接口，并检查实际业务响应。
for (let round = 0; round < 20; round++) {
  await Promise.all(workloads.map(workload => request(workload, false)))
}
const started = performance.now()
const active = new Set()
for (let index = 0; index < count; index++) {
  const wait = started + index * 1000 / rate - performance.now()
  if (wait > 0) await delay(wait)
  while (active.size >= 16) await Promise.race(active)
  const pending = request(workloads[index % workloads.length], true)
  active.add(pending)
  pending.finally(() => active.delete(pending))
}
await Promise.all(active)
function summarize(items) {
  const values = items.map(item => item.milliseconds).sort((a, b) => a - b)
  return { count: values.length, medianMs: values.length ? values[Math.floor(values.length * .5)] : null,
    p95Ms: values.length ? values[Math.min(values.length - 1, Math.ceil(values.length * .95) - 1)] : null,
    maxMs: values.length ? values.at(-1) : null, bytes: items.reduce((sum, item) => sum + item.bytes, 0) }
}
const report = { baseUrl: base.origin, requests: count, targetRate: rate, elapsedMs: performance.now() - started,
  ...summarize(samples), failureCount: failures.length, failures: failures.slice(0, 10),
  responseHashes: Object.fromEntries(hashes),
  perWorkload: Object.fromEntries(workloads.map(workload => [workload.name, summarize(samples.filter(sample => sample.workload === workload.name))])) }
await writeFile(outputFile, JSON.stringify(report, null, 2))
console.log(JSON.stringify(report))
if (failures.length || samples.length !== count) process.exitCode = 1
