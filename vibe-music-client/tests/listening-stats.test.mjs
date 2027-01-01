import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import ts from 'typescript'
import vm from 'node:vm'

function loadModule(path, dependencies = {}) {
  const source = readFileSync(new URL(path, import.meta.url), 'utf8')
  const exports = {}
  vm.runInNewContext(
    ts.transpileModule(source, {
      compilerOptions: {
        module: ts.ModuleKind.CommonJS,
        target: ts.ScriptTarget.ES2022,
      },
    }).outputText,
    {
      exports,
      console,
      Date,
      Math,
      Number,
      Promise,
      Intl,
      globalThis: { crypto: undefined },
      require(name) {
        if (dependencies[name]) return dependencies[name]
        throw new Error(`Unexpected import: ${name}`)
      },
    }
  )
  return exports
}

const history = loadModule('../src/utils/playHistory.ts')
const stats = loadModule('../src/utils/listeningStats.ts', {
  './playHistory': history,
})

function fixture(start = '2027-01-01T12:00:00+08:00', reporter) {
  let time = Date.parse(start)
  const calls = []
  const tracker = new stats.ListeningTracker(
    (snapshot, exiting) => {
      calls.push({ ...snapshot, exiting })
      return reporter?.(snapshot)
    },
    () => time
  )
  return {
    tracker,
    calls,
    advance(from, to, { duration = 200, rate = 1, playing = true } = {}) {
      for (
        let position = from + 0.25 * rate;
        position <= to;
        position += 0.25 * rate
      ) {
        time += 250
        tracker.tick(position, duration, playing, rate)
      }
    },
    elapse(ms) {
      time += ms
    },
  }
}

test('listening calendar uses Beijing time even for timestamps on the previous UTC day', () => {
  assert.equal(
    stats.listeningDate(Date.parse('2026-12-31T16:00:00Z')),
    '2027-01-01'
  )
  assert.equal(
    stats.listeningDate(Date.parse('2026-12-31T15:59:59Z')),
    '2026-12-31'
  )
})

test('reports at qualification and keeps measuring after the effective-play threshold', () => {
  const { tracker, calls, advance } = fixture()
  tracker.start(10)
  assert.equal(calls.length, 0)
  advance(0, 42)
  tracker.flush()
  assert.equal(calls[0].listenedSeconds, 5)
  assert.equal(calls[0].effectivePlay, true)
  assert.equal(calls.at(-1).listenedSeconds, 42)
  assert.equal(new Set(calls.map((call) => call.playId)).size, 1)
  assert.equal(
    calls.length,
    4,
    '5-second qualification, 20/35-second heartbeats, final snapshot'
  )
})

test('pause time is excluded and resume does not create a new effective play', () => {
  const { tracker, calls, advance, elapse } = fixture()
  tracker.start(10)
  advance(0, 6)
  tracker.flush()
  elapse(60000)
  tracker.tick(6, 200, false)
  tracker.start(10)
  tracker.sync(6)
  advance(6, 10)
  tracker.flush()
  assert.equal(calls.at(-1).listenedSeconds, 10)
  assert.equal(calls[0].playId, calls.at(-1).playId)
})

test('forward/backward seeks and buffering never turn into listening time', () => {
  const { tracker, calls, advance, elapse } = fixture()
  tracker.start(10)
  advance(0, 3)
  elapse(250)
  tracker.tick(150, 200, true)
  tracker.sync(150)
  advance(150, 152)
  tracker.sync(20)
  elapse(20000)
  tracker.tick(20, 200, true)
  advance(20, 22)
  tracker.flush()
  assert.equal(calls.at(-1).listenedSeconds, 7)
})

test('background playback counts actual advancing audio and 2x speed counts wall time', () => {
  const { tracker, calls, elapse, advance } = fixture()
  tracker.start(10)
  elapse(30000)
  tracker.tick(30, 200, true)
  tracker.sync(30)
  advance(30, 50, { rate: 2 })
  tracker.flush()
  assert.equal(calls.at(-1).listenedSeconds, 40)
})

test('time that is paused even with a changed currentTime does not qualify', () => {
  const { tracker, calls, advance } = fixture()
  tracker.start(10)
  advance(0, 20, { playing: false })
  tracker.flush()
  assert.equal(calls.length, 0)
})

test('short songs qualify at half their length; subthreshold listening retains only duration', () => {
  const { tracker, calls, advance } = fixture()
  tracker.start(10)
  advance(0, 2, { duration: 4 })
  assert.equal(calls.at(-1).effectivePlay, true)
  tracker.start(11)
  advance(0, 2)
  tracker.finish()
  assert.equal(calls.at(-1).songId, 11)
  assert.equal(calls.at(-1).listenedSeconds, 2)
  assert.equal(calls.at(-1).effectivePlay, false)
})

test('song changes and explicit replay have distinct ids and do not share elapsed time', () => {
  const { tracker, calls, advance } = fixture()
  tracker.start(10)
  advance(0, 8)
  tracker.start(11)
  advance(0, 6)
  tracker.start(11, true)
  advance(0, 7)
  tracker.finish()
  const latest = new Map(calls.map((call) => [call.playId, call]))
  assert.equal(latest.size, 3)
  assert.deepEqual(
    [...latest.values()].map((call) => call.listenedSeconds),
    [8, 6, 7]
  )
})

test('cross-midnight playback splits time and counts qualification on just one day', () => {
  const { tracker, calls, advance } = fixture('2027-01-01T23:59:56+08:00')
  tracker.start(10)
  advance(0, 10)
  tracker.flush()
  const latest = new Map(calls.map((call) => [call.listenDate, call]))
  assert.equal(latest.get('2027-01-01').listenedSeconds, 4)
  assert.equal(latest.get('2027-01-01').effectivePlay, false)
  assert.equal(latest.get('2027-01-02').listenedSeconds, 6)
  assert.equal(latest.get('2027-01-02').effectivePlay, true)
  assert.equal(new Set(calls.map((call) => call.playId)).size, 1)
})

test('one delayed media event spanning midnight is split and does not qualify twice', () => {
  const { tracker, calls, elapse } = fixture('2027-01-01T23:59:50+08:00')
  tracker.start(10)
  elapse(20000)
  tracker.tick(20, 200, true)
  tracker.flush()
  assert.equal(calls[0].listenedSeconds, 10)
  assert.equal(calls[0].effectivePlay, true)
  assert.equal(calls.at(-1).listenedSeconds, 10)
  assert.equal(calls.at(-1).effectivePlay, false)
})

test('discarding on logout never flushes old time with the next account', () => {
  const { tracker, calls, advance } = fixture()
  tracker.start(10)
  advance(0, 4)
  tracker.discard()
  tracker.flush(true)
  assert.equal(calls.length, 0)
  tracker.start(10)
  advance(0, 5)
  assert.equal(calls.length, 1)
  assert.equal(calls[0].listenedSeconds, 5)
})

test('page exit resends the latest snapshot safely and reporting errors never interrupt playback', async () => {
  const { tracker, calls, advance } = fixture(undefined, () =>
    Promise.reject(new Error('offline'))
  )
  tracker.start(10)
  advance(0, 5)
  tracker.flush(true)
  assert.equal(calls.length, 2)
  assert.equal(calls[0].playId, calls[1].playId)
  assert.equal(calls[1].exiting, true)
  advance(5, 21)
  tracker.finish()
  assert.equal(calls.at(-1).listenedSeconds, 21)
  await new Promise((resolve) => setImmediate(resolve))
})

test('non-local ids, invalid media positions and invalid playback rates cannot produce time', () => {
  const { tracker, calls, elapse } = fixture()
  tracker.start(NaN)
  elapse(10000)
  tracker.tick(10, 100)
  tracker.start(10)
  elapse(1000)
  tracker.tick(NaN, 100)
  elapse(1000)
  tracker.tick(1, 100, true, 0)
  tracker.flush()
  assert.equal(calls.length, 0)
})

test('duration formatting preserves seconds and displays minutes and hours', () => {
  assert.equal(stats.formatListeningTime(0), '0 秒')
  assert.equal(stats.formatListeningTime(59.8), '59 秒')
  assert.equal(stats.formatListeningTime(65), '1 分 5 秒')
  assert.equal(stats.formatListeningTime(3661), '1 小时 1 分')
  assert.equal(stats.formatListeningTime(NaN), '0 秒')
})

test('statistics API passes the range and cancellation signal; snapshots have no account parameter', async () => {
  const calls = []
  const api = loadModule('../src/api/listeningStats.ts', {
    '@/utils/http': {
      http: async (...args) => {
        calls.push(args)
        return { code: 0 }
      },
    },
  })
  const signal = new AbortController().signal
  await api.getListeningStatistics(30, signal)
  const snapshot = {
    songId: 10,
    playId: 'play-1',
    listenDate: '2027-01-01',
    listenedSeconds: 20,
    effectivePlay: true,
  }
  await api.recordListening(snapshot, signal)
  assert.equal(calls[0][0], 'get')
  assert.equal(calls[0][1], '/play-history/statistics')
  assert.equal(calls[0][2].params.days, 30)
  assert.equal(calls[0][2].signal, signal)
  assert.equal(calls[1][1], '/play-history/listening')
  assert.equal(calls[1][2].data, snapshot)
  assert.equal(calls[1][2].signal, signal)
  assert.equal(calls[1][2].headers['X-Silent-Request'], '1')
  assert.equal('userId' in calls[1][2].data, false)
})
