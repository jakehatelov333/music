import { readFileSync, statSync } from 'node:fs'
import { resolve, join } from 'node:path'
import { gzipSync } from 'node:zlib'

// Usage: node workflows/scripts/measure-client.mjs <vite-build-with-manifest> [client|admin]
// Bytes are minified file size and gzip level 9, not measured network transfer.
const directory = resolve(process.argv[2] || '')
const target = process.argv[3] || 'client'
if (!['client', 'admin'].includes(target)) throw new Error('Expected client or admin target')
const manifest = JSON.parse(readFileSync(join(directory, '.vite/manifest.json'), 'utf8'))
const entry = Object.keys(manifest).find((key) => manifest[key].isEntry)
if (!entry) throw new Error('No Vite entry found')

function measure(roots) {
  const visited = new Set()
  const files = new Set()
  function visit(key) {
    if (visited.has(key)) return
    const chunk = manifest[key]
    if (!chunk) throw new Error(`Missing manifest key: ${key}`)
    visited.add(key)
    files.add(chunk.file)
    for (const css of chunk.css || []) files.add(css)
    for (const dependency of chunk.imports || []) visit(dependency)
  }
  roots.forEach(visit)
  const result = { jsFiles: 0, jsBytes: 0, jsGzipBytes: 0, cssFiles: 0, cssBytes: 0, cssGzipBytes: 0 }
  for (const file of files) {
    const type = file.endsWith('.js') ? 'js' : file.endsWith('.css') ? 'css' : null
    if (!type) continue
    result[`${type}Files`]++
    result[`${type}Bytes`] += statSync(join(directory, file)).size
    result[`${type}GzipBytes`] += gzipSync(readFileSync(join(directory, file)), { level: 9 }).length
  }
  return { ...result, files: [...files].sort() }
}

const scenarios = { bootstrap: measure([entry]) }
const pages = target === 'admin' ? [
  ['login', 'src/views/login/index.vue', false],
  ['welcome', 'src/views/welcome/index.vue', true],
  ['songs', 'src/views/song/index.vue', true],
  ['aiOverview', 'src/views/ai-observability/overview/index.vue', true],
] : [
  ['landing', 'src/pages/landing/index.vue', false],
  ['login', 'src/pages/LoginPage.vue', false],
  ['library', 'src/pages/library/index.vue', true],
  ['listeningStats', 'src/pages/listening-stats/index.vue', true],
]
for (const [name, path, shell] of pages) {
  const roots = [entry, path]
  if (shell && manifest['src/layout/index.vue']) roots.push('src/layout/index.vue')
  scenarios[name] = measure(roots)
}
console.log(JSON.stringify({ directory, method: 'Vite static import closure; excludes unopened dynamic components and media', scenarios }, null, 2))
