import { http } from '@/utils/http'
import type { Result } from '@/api/system'
import type { ListeningSnapshot } from '@/utils/listeningStats'

export interface ListeningDay {
  day: string
  listenedSeconds: number
  playCount: number
}

export interface ListeningSong {
  songId: number
  songName: string
  artistName: string
  coverUrl: string | null
  audioUrl: string
  duration: string
  albumId: number | null
  album: string | null
  listenedSeconds: number
  playCount: number
}

export interface ListeningStatistics {
  days: number
  startDate: string
  endDate: string
  timeZone: string
  overview: {
    listenedSeconds: number
    playCount: number
    songCount: number
    activeDays: number
  }
  daily: ListeningDay[]
  topSongs: ListeningSong[]
}

export const getListeningStatistics = (days: 7 | 30, signal?: AbortSignal) =>
  http<Result<ListeningStatistics>>('get', '/play-history/statistics', {
    params: { days },
    signal,
  })

export const recordListening = (
  snapshot: ListeningSnapshot,
  signal?: AbortSignal
) =>
  http<Result>('post', '/play-history/listening', {
    data: snapshot,
    signal,
    headers: { 'X-Silent-Request': '1' },
  })
