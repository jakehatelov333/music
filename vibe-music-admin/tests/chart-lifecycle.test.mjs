import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import vm from 'node:vm'
import { createRequire } from 'node:module'
import ts from 'typescript'
import { createRenderer, h, nextTick, ref, shallowRef } from 'vue'

// 用真实 Vue 挂载、watch 队列和卸载流程，替换需要浏览器 Canvas 的引擎边界。
const require = createRequire(import.meta.url)
const source = readFileSync(new URL('../src/plugins/echarts.ts', import.meta.url), 'utf8')
const javascript = ts.transpileModule(source, { compilerOptions: { module: ts.ModuleKind.CommonJS } }).outputText

function harness({ mount = true, initial = true } = {}) {
  const charts = [], observers = []
  const echarts = {
    use() {},
    init(element, theme) {
      const chart = { element, theme, options: [], disposed: false, resizes: 0,
        setOption(value) { assert.equal(this.disposed, false); this.options.push(value) },
        resize() { assert.equal(this.disposed, false); this.resizes++ },
        dispose() { assert.equal(this.disposed, false); this.disposed = true } }
      charts.push(chart)
      return chart
    }
  }
  class Observer {
    constructor(callback) { this.callback = callback; this.active = false; observers.push(this) }
    observe(element) { this.element = element; this.active = true }
    disconnect() { this.active = false }
  }
  const exports = {}
  vm.runInNewContext(javascript, { exports, ResizeObserver: Observer,
    require(name) { return name === 'vue' ? require('vue') : name === 'echarts/core' ? echarts : {} } })
  const renderer = createRenderer({
    createElement: type => ({ type, parent: null, children: [], clientWidth: 600, clientHeight: 300 }),
    createText: text => ({ text }), createComment: text => ({ text }),
    setText(node, text) { node.text = text }, setElementText(node, text) { node.text = text },
    patchProp() {}, parentNode: node => node.parent, nextSibling: () => null,
    insert(node, parent) { node.parent = parent; parent.children.push(node) },
    remove(node) { const siblings = node.parent?.children; if (siblings) siblings.splice(siblings.indexOf(node), 1); node.parent = null }
  })
  const target = shallowRef(), theme = ref('light'), visible = ref(true)
  let api
  const app = renderer.createApp({ setup() {
    api = exports.useECharts(target, { theme })
    if (initial) api.setOptions({ series: [{ type: 'bar', data: [1, 2] }] })
    return () => visible.value ? h('div', { ref: target, key: 'chart' }) : h('section', { key: 'empty' })
  } })
  const root = { children: [] }
  if (mount) app.mount(root)
  return { app, root, charts, observers, target, theme, visible, get api() { return api } }
}

test('图表在容器和数据都就绪后创建，数据更新复用实例', async () => {
  const fixture = harness({ initial: false })
  await nextTick()
  assert.equal(fixture.charts.length, 0)
  fixture.api.setOptions({ series: [{ type: 'bar', data: [3] }] })
  await nextTick()
  const chart = fixture.charts[0]
  assert.equal(chart.options.at(-1).series[0].data[0], 3)
  fixture.api.setOptions({ series: [{ type: 'bar', data: [9] }] })
  await nextTick()
  assert.equal(fixture.charts.length, 1)
  assert.equal(chart.options.at(-1).series[0].data[0], 9)
  fixture.app.unmount()
})

test('主题变化释放旧实例和观察器，新实例保留数据', async () => {
  const fixture = harness()
  await nextTick()
  fixture.theme.value = 'dark'
  await nextTick()
  assert.equal(fixture.charts.length, 2)
  assert.equal(fixture.charts[0].disposed, true)
  assert.equal(fixture.observers[0].active, false)
  assert.equal(fixture.charts[1].theme, 'dark')
  assert.equal(fixture.charts[1].options.at(-1).series[0].data[0], 1)
  fixture.app.unmount()
})

test('v-if 隐藏图表立即释放，再显示使用新容器和当前数据', async () => {
  const fixture = harness()
  await nextTick()
  const firstElement = fixture.target.value
  fixture.visible.value = false
  await nextTick()
  assert.equal(fixture.charts[0].disposed, true)
  assert.equal(fixture.observers[0].active, false)
  fixture.api.setOptions({ series: [{ type: 'line', data: [7] }] })
  fixture.visible.value = true
  await nextTick()
  assert.equal(fixture.charts.length, 2)
  assert.notEqual(fixture.target.value, firstElement)
  assert.equal(fixture.charts[1].options.at(-1).series[0].data[0], 7)
  fixture.app.unmount()
})

test('快速离开页面取消尚未执行的初始化，旧回调不能重建图表', async () => {
  const fixture = harness({ initial: false })
  fixture.api.setOptions({ series: [] })
  fixture.app.unmount()
  fixture.api.setOptions({ series: [] })
  await nextTick()
  assert.equal(fixture.charts.length, 0)
  assert.equal(fixture.observers.length, 0)
})

test('组件卸载后，已排队的 resize 回调不会访问已销毁实例', async () => {
  const fixture = harness()
  await nextTick()
  const chart = fixture.charts[0], observer = fixture.observers[0]
  observer.callback()
  assert.equal(chart.resizes, 1)
  fixture.app.unmount()
  observer.callback()
  assert.equal(chart.resizes, 1)
  assert.equal(chart.disposed, true)
  assert.equal(observer.active, false)
})

test('连续挂载、更新、卸载不留下活跃图表或尺寸观察器', async () => {
  for (let index = 0; index < 25; index++) {
    const fixture = harness()
    await nextTick()
    fixture.api.setOptions({ series: [{ type: 'pie', data: [index] }] })
    fixture.theme.value = 'dark'
    fixture.app.unmount()
    await nextTick()
    assert.ok(fixture.charts.every(chart => chart.disposed))
    assert.ok(fixture.observers.every(observer => !observer.active))
  }
})
