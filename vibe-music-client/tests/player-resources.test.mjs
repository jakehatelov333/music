import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import vm from 'node:vm'
import ts from 'typescript'
import { createApp, nextTick } from 'vue'
import * as pinia from 'pinia'
import persistedState from 'pinia-plugin-persistedstate'

function load(path, dependencies, globals = {}) {
  const exports = {}
  vm.runInNewContext(ts.transpileModule(readFileSync(new URL(path, import.meta.url), 'utf8'), {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 },
  }).outputText.replaceAll('import.meta.env', '({ DEV: true })'), {
    exports, console, AbortController, ...globals,
    require(name) {
      if (name in dependencies) return dependencies[name]
      throw new Error(`Unexpected import: ${name}`)
    },
  })
  return exports
}

const track = { id: '1', title: '测试歌曲', artist: '测试歌手', album: '', cover: '', url: '/test-silent.mp3', duration: 180000, likeStatus: 0 }

test('restores queue and mute while excluding old page results from hydration and persistence', async () => {
  let stored = JSON.stringify({ trackList: [track], currentSongIndex: 0, volume: 0, quality: 'exhigh', currentPageSongs: Array(1000).fill(track) })
  const oldBytes = Buffer.byteLength(stored)
  const storage = { getItem: () => stored, setItem: (_key, value) => { stored = value } }
  const config = load('../src/stores/helper/persist.ts', {}, { localStorage: storage })
  const { AudioStore } = load('../src/stores/modules/audio.ts', {
    pinia, '@/stores/helper/persist': config, '@/mock': { trackListData: [] },
  })
  const instance = pinia.createPinia().use(persistedState)
  createApp({}).use(instance)
  const audio = AudioStore(instance)
  assert.equal(audio.volume, 0)
  assert.equal(audio.trackList[0].id, '1')
  assert.equal(audio.currentPageSongs.length, 0)
  audio.setCurrentPageSongs(Array(1000).fill(track))
  await nextTick()
  audio.$persist()
  const saved = JSON.parse(stored)
  assert.equal(saved.currentPageSongs, undefined)
  assert.equal(saved.trackList.length, 1)
  assert.equal(saved.volume, 0)
  assert.ok(Buffer.byteLength(stored) < oldBytes / 100)
  console.log(`PLAYER_STORAGE_BENCH pageSongs=1000 queueSongs=1 bytes=${oldBytes}->${Buffer.byteLength(stored)}`)
  audio.$dispose()
})

function playerFixture() {
  const mounted = [], unmounted = [], media = [], windowListeners = new Map()
  class FakeAudio {
    constructor(source) { this.sourceAtConstruction = source; this.listeners = new Map(); this.currentTime = 0; this.duration = 180; this.paused = true; this.playbackRate = 1; this.loads = 0; media.push(this) }
    set src(value) { this.preloadAtSourceAssignment = this.preload; this.source = value }
    get src() { return this.source }
    addEventListener(name, callback) { this.listeners.set(name, callback) }
    removeEventListener(name, callback) { if (this.listeners.get(name) === callback) this.listeners.delete(name) }
    removeAttribute(name) { if (name === 'src') this.source = undefined }
    load() { this.loads++ }
    play() { this.paused = false; return Promise.resolve() }
    pause() { this.paused = true }
  }
  class Tracker { start() {} tick() {} flush() {} sync() {} finish() {} fail() {} dispose() {} discard() {} }
  const store = { trackList: [track], currentSongIndex: 0, volume: 0 }
  const { AudioPlayer } = load('../src/hooks/useAudioPlayer.ts', {
    '@/mock': { defaultSong: {} }, 'element-plus': { ElNotification() {} },
    '@/api': { urlV1() { throw new Error('Unexpected external media lookup') } },
    '@/api/playHistory': { recordPlay() { throw new Error('Guest must not write history') } },
    '@/utils/playHistory': { PlaybackTracker: Tracker },
    '@/stores/modules/user': { UserStore: () => ({ isLoggedIn: false }) },
    '@/api/listeningStats': { recordListening() { throw new Error('Guest must not write statistics') } },
    '@/utils/listeningStats': { ListeningTracker: Tracker },
  }, {
    Audio: FakeAudio, AudioStore: () => store,
    ref: (value) => ({ value }), computed: (getter) => ({ get value() { return getter() } }),
    watch() {}, onMounted: (callback) => mounted.push(callback), onUnmounted: (callback) => unmounted.push(callback),
    window: { addEventListener: (name, callback) => windowListeners.set(name, callback), removeEventListener: (name, callback) => { if (windowListeners.get(name) === callback) windowListeners.delete(name) } },
  })
  const player = AudioPlayer()
  mounted.forEach((callback) => callback())
  return { player, media, windowListeners, unmount: () => unmounted.forEach((callback) => callback()) }
}

test('idle player only preloads metadata and preserves authoritative duration and mute', () => {
  const { player, media, unmount } = playerFixture()
  assert.equal(media[0].sourceAtConstruction, undefined)
  assert.equal(media[0].preloadAtSourceAssignment, 'metadata')
  assert.equal(media[0].loads, 0)
  assert.equal(media[0].paused, true)
  assert.equal(player.duration.value, 0)
  media[0].listeners.get('loadedmetadata')()
  assert.equal(player.duration.value, 180)
  assert.equal(media[0].volume, 0)
  player.play()
  assert.equal(media[0].paused, false)
  unmount()
})

test('leaving the player stops playback and releases source and all listeners', () => {
  const { player, media, windowListeners, unmount } = playerFixture()
  player.play()
  unmount()
  assert.equal(media[0].paused, true)
  assert.equal(media[0].src, undefined)
  assert.equal(media[0].loads, 1)
  assert.equal(media[0].listeners.size, 0)
  assert.equal(windowListeners.size, 0)
  assert.equal(player.audioElement.value, null)
  assert.equal(player.isPlaying.value, false)
})
