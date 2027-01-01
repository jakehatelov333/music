import { createPlayId, effectivePlayThreshold } from './playHistory'

export interface ListeningSnapshot {
  songId: number
  playId: string
  listenDate: string
  listenedSeconds: number
  effectivePlay: boolean
}

const dayFormatter = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
})

export function listeningDate(timestamp: number): string {
  return dayFormatter.format(new Date(timestamp))
}

export function formatListeningTime(seconds: number): string {
  const value = Math.max(0, Math.floor(Number.isFinite(seconds) ? seconds : 0))
  if (value < 60) return `${value} 秒`
  if (value < 3600) return `${Math.floor(value / 60)} 分 ${value % 60} 秒`
  return `${Math.floor(value / 3600)} 小时 ${Math.floor((value % 3600) / 60)} 分`
}

/** Collect actual media progress, bounded by elapsed wall time. No persistent queue. */
export class ListeningTracker {
  private songId = 0
  private playId = ''
  private day = ''
  private dayMilliseconds = 0
  private totalMilliseconds = 0
  private qualified = false
  private effectiveToday = false
  private lastSentSeconds = 0
  private lastSentEffective = false
  private lastPosition = 0
  private lastAt = 0

  constructor(
    private readonly report: (
      snapshot: ListeningSnapshot,
      exiting: boolean
    ) => void | Promise<void>,
    private readonly now: () => number = Date.now
  ) {}

  start(songId: number, restart = false): void {
    if (!Number.isSafeInteger(songId) || songId <= 0) return
    if (this.songId === songId && !restart) return
    this.finish()
    this.songId = songId
    this.playId = createPlayId()
    this.day = listeningDate(this.now())
    this.sync(0)
  }

  /** Seeks, pauses, buffering and resumed playback set a fresh baseline. */
  sync(position: number): void {
    this.lastPosition = Number.isFinite(position) ? position : 0
    this.lastAt = this.now()
  }

  tick(position: number, duration: number, playing = true, rate = 1): void {
    const timestamp = this.now()
    const elapsed = Math.max(0, (timestamp - this.lastAt) / 1000)
    const advance = position - this.lastPosition
    this.lastAt = timestamp
    this.lastPosition = Number.isFinite(position) ? position : 0
    if (
      !this.songId ||
      !playing ||
      !Number.isFinite(position) ||
      !Number.isFinite(rate) ||
      rate <= 0 ||
      advance <= 0 ||
      elapsed <= 0 ||
      advance > elapsed * rate + 1
    )
      return

    // A fast seek never turns into listening time. At 2x, 2 media seconds count as 1 second.
    const milliseconds = Math.min(elapsed, advance / rate) * 1000
    const threshold = effectivePlayThreshold(duration) * 1000
    let cursor = timestamp - milliseconds
    while (cursor < timestamp) {
      const day = listeningDate(cursor)
      if (day !== this.day) {
        this.flush()
        this.day = day
        this.dayMilliseconds = 0
        this.effectiveToday = false
        this.lastSentSeconds = 0
        this.lastSentEffective = false
      }
      const midnight = Date.parse(`${day}T00:00:00+08:00`) + 86400000
      const end = Math.min(timestamp, midnight)
      const part = end - cursor
      this.dayMilliseconds += part
      this.totalMilliseconds += part
      if (!this.qualified && this.totalMilliseconds >= threshold) {
        this.qualified = true
        this.effectiveToday = true
      }
      cursor = end
    }
    // First qualified play appears promptly; later heartbeats are at most every 15 seconds.
    if (
      (this.effectiveToday && !this.lastSentEffective) ||
      Math.floor(this.dayMilliseconds / 1000) - this.lastSentSeconds >= 15
    )
      this.flush()
  }

  flush(exiting = false): void {
    if (!this.songId) return
    const seconds = Math.min(86400, Math.floor(this.dayMilliseconds / 1000))
    if (seconds === 0 && !this.effectiveToday) return
    if (
      !exiting &&
      seconds === this.lastSentSeconds &&
      this.effectiveToday === this.lastSentEffective
    )
      return
    const snapshot: ListeningSnapshot = {
      songId: this.songId,
      playId: this.playId,
      listenDate: this.day,
      listenedSeconds: seconds,
      effectivePlay: this.effectiveToday,
    }
    this.lastSentSeconds = seconds
    this.lastSentEffective = this.effectiveToday
    try {
      const pending = this.report(snapshot, exiting)
      if (pending && typeof pending.catch === 'function')
        void pending.catch(() => {})
    } catch {
      /* A statistics failure must never interrupt audio playback. */
    }
  }

  finish(): void {
    this.flush()
    this.discard()
  }

  /** Account changes discard unsent time instead of sending it with the next user's token. */
  discard(): void {
    this.songId = 0
    this.playId = ''
    this.day = ''
    this.dayMilliseconds = 0
    this.totalMilliseconds = 0
    this.qualified = false
    this.effectiveToday = false
    this.lastSentSeconds = 0
    this.lastSentEffective = false
    this.lastPosition = 0
    this.lastAt = this.now()
  }
}
