import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import vm from 'node:vm'
import ts from 'typescript'
import { effectScope, nextTick } from 'vue'

const require = createRequire(import.meta.url)
function load(relativePath, imports) {
  const source = readFileSync(new URL(relativePath, import.meta.url), 'utf8')
  const code = ts.transpileModule(source, { compilerOptions: { module: ts.ModuleKind.CommonJS } }).outputText
  const exports = {}
  vm.runInNewContext(code, { exports, AbortController, require: name => imports[name] ?? require(name) })
  return exports
}
const { useListeningStatistics } = load('../src/views/listening-statistics/useListeningStatistics.ts', {
  '@/api/listeningStatistics': {}
})
const row = id => ({ userId: id, username: 'listener' + id, userAvatar: null, listenedSeconds: 0, playCount: 0, lastListenedAt: null })
const page = (ids = [1], days = 7, total = ids.length) => ({ code: 0, data: { days, startDate: '2026-12-27', endDate: '2027-01-02', total, items: ids.map(row) } })
const detail = id => ({ code: 0, data: { user: row(id), statistics: { daily: [], overview: { listenedSeconds: 0 } }, topArtists: [] } })
const httpError = status => ({ response: { status } })
async function settle() { await Promise.resolve(); await nextTick(); await Promise.resolve() }
function harness() {
  const lists = [], details = []
  function pending(target, args, signal) {
    return new Promise((resolve, reject) => target.push({ args, signal, resolve, reject }))
  }
  const scope = effectScope()
  const model = scope.run(() => useListeningStatistics({
    users: (query, signal) => pending(lists, query, signal),
    detail: (id, days, signal) => pending(details, { id, days }, signal)
  }))
  return { model, lists, details, stop: () => scope.stop() }
}

test('首次加载使用有界默认分页，401 如实显示且支持重试', async () => {
  const f = harness(), m = f.model
  assert.deepEqual({ ...f.lists[0].args }, { days: 7, keyword: '', sort: 'time', pageNum: 1, pageSize: 20 })
  f.lists[0].reject(httpError(401)); await settle()
  assert.match(m.error.value, /登录已过期/)
  assert.equal(m.users.value, null)
  const retry = m.loadUsers()
  f.lists[1].resolve(page()); await retry
  assert.equal(m.error.value, '')
  assert.equal(m.users.value.items[0].listenedSeconds, 0)
  assert.equal(m.loading.value, false)
  f.stop()
})

test('切换周期取消旧请求，迟到成功不能覆盖新周期或提前结束加载', async () => {
  const f = harness(), m = f.model
  m.query.days = 30; await settle()
  assert.equal(f.lists[0].signal.aborted, true)
  f.lists[0].resolve(page([1], 7)); await settle()
  assert.equal(m.users.value, null)
  assert.equal(m.loading.value, true)
  f.lists[1].resolve(page([2], 30)); await settle()
  assert.equal(m.users.value.days, 30)
  assert.equal(m.users.value.items[0].userId, 2)
  f.stop()
})

test('旧请求迟到失败不能清除当前成功结果或显示错误', async () => {
  const f = harness(), m = f.model
  m.query.sort = 'plays'; await settle()
  f.lists[1].resolve(page([2])); await settle()
  f.lists[0].reject(httpError(403)); await settle()
  assert.equal(m.users.value.items[0].userId, 2)
  assert.equal(m.error.value, '')
  f.stop()
})

test('搜索裁去两端空格并重置页码，排序和每页数量改变回到首页', async () => {
  const f = harness(), m = f.model
  f.lists[0].resolve(page([1], 7, 200)); await settle()
  m.query.pageNum = 4; await settle()
  m.search(' beta '); await settle()
  assert.equal(f.lists.at(-1).args.keyword, 'beta')
  assert.equal(f.lists.at(-1).args.pageNum, 1)
  m.query.pageNum = 3; await settle()
  m.query.sort = 'recent'; await settle()
  assert.equal(f.lists.at(-1).args.pageNum, 1)
  m.query.pageNum = 2; await settle()
  m.query.pageSize = 50; await settle()
  assert.equal(f.lists.at(-1).args.pageNum, 1)
  assert.equal(f.lists.at(-1).args.pageSize, 50)
  f.stop()
})

test('切换详情用户时立即清除旧详情，迟到响应不能串入另一位用户', async () => {
  const f = harness(), m = f.model
  m.openDetail(row(1)); m.openDetail(row(2))
  assert.equal(f.details[0].signal.aborted, true)
  f.details[0].resolve(detail(1)); await settle()
  assert.equal(m.detail.value, null)
  assert.equal(m.detailLoading.value, true)
  f.details[1].resolve(detail(2)); await settle()
  assert.equal(m.detail.value.user.userId, 2)
  assert.equal(m.detailLoading.value, false)
  m.openDetail(row(3))
  assert.equal(m.detail.value, null)
  m.closeDetail(); f.details[2].resolve(detail(3)); await settle()
  assert.equal(m.selectedUser.value, null)
  assert.equal(m.detail.value, null)
  f.stop()
})

test('详情 404 和 403 不伪装成空统计，重试可恢复', async () => {
  const f = harness(), m = f.model
  m.openDetail(row(1)); f.details[0].reject(httpError(404)); await settle()
  assert.match(m.detailError.value, /用户不存在/)
  const retry = m.loadDetail(); f.details[1].resolve(detail(1)); await retry
  assert.equal(m.detailError.value, '')
  assert.equal(m.detail.value.user.userId, 1)
  m.openDetail(row(2)); f.details[2].reject(httpError(403)); await settle()
  assert.match(m.detailError.value, /管理员权限/)
  f.stop()
})

test('周期改变关闭详情并取消请求，页面销毁后所有迟到结果保持无效', async () => {
  const f = harness(), m = f.model
  m.openDetail(row(1)); m.query.days = 30; await settle()
  assert.equal(f.details[0].signal.aborted, true)
  assert.equal(m.selectedUser.value, null)
  f.details[0].resolve(detail(1)); await settle()
  assert.equal(m.detail.value, null)
  m.openDetail(row(2)); f.stop()
  assert.equal(f.details[1].signal.aborted, true)
  assert.equal(f.lists.at(-1).signal.aborted, true)
  f.details[1].resolve(detail(2)); f.lists.at(-1).resolve(page([2], 30)); await settle()
  assert.equal(m.detail.value, null)
  assert.equal(m.users.value, null)
})

test('业务错误支持重试，删除末页用户后自动回到有效页', async () => {
  const f = harness(), m = f.model
  f.lists[0].resolve({ code: 1, data: null }); await settle()
  assert.match(m.error.value, /加载失败/)
  m.query.pageNum = 3; await settle()
  f.lists.at(-1).resolve(page([], 7, 21)); await settle()
  assert.equal(m.query.pageNum, 2)
  assert.equal(f.lists.at(-1).args.pageNum, 2)
  f.lists.at(-1).resolve(page([21], 7, 21)); await settle()
  assert.equal(m.users.value.items[0].userId, 21)
  f.stop()
})

test('API 只调用管理员读接口，并将分页和取消信号完整传递', async () => {
  const calls = []
  const api = load('../src/api/listeningStatistics.ts', { '@/utils/http': { http: { request: (...args) => { calls.push(args); return Promise.resolve({ code: 0 }) } } } })
  const signal = new AbortController().signal
  const query = { days: 30, keyword: 'alpha_one', sort: 'plays', pageNum: 2, pageSize: 10 }
  await api.getListeningUsers(query, signal)
  await api.getListeningDetail(42, 30, signal)
  assert.equal(calls[0][0], 'get')
  assert.equal(calls[0][1], '/admin/listening-statistics/users')
  assert.equal(calls[0][2].params, query)
  assert.equal(calls[0][2].signal, signal)
  assert.equal(calls[1][1], '/admin/listening-statistics/users/42')
  assert.equal(calls[1][2].params.days, 30)
  assert.equal(calls[1][2].signal, signal)
})
