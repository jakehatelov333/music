<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getListeningStatistics } from '@/api/listeningStats'
import type { ListeningSong, ListeningStatistics } from '@/api/listeningStats'
import { formatListeningTime } from '@/utils/listeningStats'
import { UserStore } from '@/stores/modules/user'
import { AudioStore } from '@/stores/modules/audio'
import { useAudioPlayer } from '@/hooks/useAudioPlayer'
import AuthTabs from '@/components/Auth/AuthTabs.vue'
import defaultAlbum from '@/assets/default_album.jpg'

defineOptions({ name: 'ListeningStatistics' })
const route = useRoute()
const user = UserStore()
const audio = AudioStore()
const player = useAudioPlayer()
const days = ref<7 | 30>(7)
const data = ref<ListeningStatistics | null>(null)
const loading = ref(false)
const error = ref('')
const authOpen = ref(false)
const selectedIndex = ref(0)
const playingId = ref<number | null>(null)
const account = computed(() =>
  user.isLoggedIn ? `${user.userInfo?.userId}:${user.userInfo?.token}` : ''
)
let request = 0
let controller = new AbortController()
const selectedDay = computed(() => data.value?.daily[selectedIndex.value])
const chartMaximum = computed(() =>
  Math.max(60, ...(data.value?.daily.map((item) => item.listenedSeconds) || []))
)
const duration = computed(() => {
  const seconds = data.value?.overview.listenedSeconds || 0
  if (seconds < 60) return { value: String(seconds), unit: '秒' }
  if (seconds < 3600) return { value: (seconds / 60).toFixed(1), unit: '分钟' }
  return { value: (seconds / 3600).toFixed(1), unit: '小时' }
})

async function load() {
  const current = ++request
  controller.abort()
  controller = new AbortController()
  const signal = controller.signal
  data.value = null
  error.value = ''
  if (!account.value || route.path !== '/listening-stats') {
    loading.value = false
    return
  }
  loading.value = true
  try {
    await player.flushListening()
    if (current !== request) return
    const result = await getListeningStatistics(days.value, signal)
    if (current !== request) return
    if (result.code !== 0 || !result.data)
      throw new Error(result.message || '暂时无法获取听歌统计')
    data.value = result.data
    selectedIndex.value = result.data.daily.length - 1
  } catch (reason) {
    if (current !== request) return
    const response = (reason as { response?: { data?: { message?: unknown } } })
      ?.response
    error.value =
      typeof response?.data?.message === 'string'
        ? response.data.message
        : '暂时无法获取听歌统计，请稍后重试'
  } finally {
    if (current === request) loading.value = false
  }
}

async function playSong(song: ListeningSong) {
  if (playingId.value !== null) return
  if (!song.audioUrl) {
    ElMessage.warning('这首歌暂时无法播放')
    return
  }
  const currentAccount = account.value
  playingId.value = song.songId
  try {
    audio.setAudioStore('trackList', [
      {
        id: String(song.songId),
        title: song.songName,
        artist: song.artistName,
        album: song.album || '',
        cover: song.coverUrl || defaultAlbum,
        url: song.audioUrl,
        duration: (Number(song.duration) || 0) * 1000,
        likeStatus: 0,
      },
    ])
    audio.setAudioStore('currentSongIndex', 0)
    await player.loadTrack()
    if (currentAccount === account.value) player.play()
  } catch {
    if (currentAccount === account.value)
      ElMessage.error('暂时无法播放这首歌曲')
  } finally {
    if (currentAccount === account.value) playingId.value = null
  }
}

function dayLabel(day: string) {
  return `${Number(day.slice(5, 7))}月${Number(day.slice(8, 10))}日`
}
function showDate(index: number) {
  return (
    days.value === 7 ||
    index === 0 ||
    index === days.value - 1 ||
    (index + 1) % 5 === 0
  )
}

// These watchers remain active in KeepAlive: discard old-account responses synchronously.
watch(
  [account, days, () => route.path],
  () => {
    playingId.value = null
    void load()
  },
  { immediate: true, flush: 'sync' }
)
onBeforeUnmount(() => {
  request++
  controller.abort()
})
</script>

<template>
  <section class="listening-stats" :aria-busy="loading">
    <header class="stats-header">
      <div>
        <h1>听歌统计</h1>
        <p v-if="data" class="stats-subtitle">
          {{ data.startDate }} 至 {{ data.endDate }}<span>按北京时间</span>
        </p>
        <p v-else class="stats-subtitle">属于你的收听记录</p>
      </div>
      <div v-if="user.isLoggedIn" class="stats-controls">
        <div class="stats-periods" role="group" aria-label="统计周期">
          <button
            v-for="period in [7, 30] as const"
            :key="period"
            type="button"
            :aria-pressed="days === period"
            @click="days = period"
          >
            近 {{ period }} 天
          </button>
        </div>
        <button
          class="stats-refresh"
          type="button"
          :disabled="loading"
          aria-label="刷新统计"
          @click="load"
        >
          <icon-ri:refresh-line />
        </button>
      </div>
    </header>

    <el-empty
      v-if="!user.isLoggedIn"
      description="登录后，查看只属于你的听歌统计"
    >
      <el-button type="primary" @click="authOpen = true">登录</el-button>
    </el-empty>
    <div v-else-if="loading" class="stats-placeholder" role="status">
      正在整理收听记录…
    </div>
    <div v-else-if="error" class="stats-placeholder" role="alert">
      <p>{{ error }}</p>
      <el-button @click="load">重新加载</el-button>
    </div>
    <template v-else-if="data">
      <dl class="stats-overview">
        <div class="stats-duration">
          <dt>听歌时长</dt>
          <dd>
            {{ duration.value }}<span>{{ duration.unit }}</span>
          </dd>
          <small>{{
            formatListeningTime(data.overview.listenedSeconds)
          }}</small>
        </div>
        <div>
          <dt>有效播放</dt>
          <dd>{{ data.overview.playCount }}<span>次</span></dd>
        </div>
        <div>
          <dt>听过歌曲</dt>
          <dd>{{ data.overview.songCount }}<span>首</span></dd>
        </div>
        <div>
          <dt>听歌天数</dt>
          <dd>{{ data.overview.activeDays }}<span>天</span></dd>
        </div>
      </dl>

      <el-empty
        v-if="data.overview.songCount === 0"
        description="这段时间还没有收听记录"
      >
        <p class="stats-empty-note">登录后播放歌曲，收听记录就会从这里开始。</p>
        <RouterLink to="/library" class="stats-primary-link"
          >去曲库听歌</RouterLink
        >
      </el-empty>
      <template v-else>
        <div class="stats-trend">
          <div class="stats-section-heading">
            <h2>每日收听</h2>
            <p v-if="selectedDay" aria-live="polite">
              {{ dayLabel(selectedDay.day)
              }}<strong>{{
                formatListeningTime(selectedDay.listenedSeconds)
              }}</strong
              ><span>{{ selectedDay.playCount }} 次播放</span>
            </p>
          </div>
          <div
            class="stats-chart"
            role="group"
            aria-label="每日听歌时长，可选择日期查看详情"
          >
            <div
              v-for="(day, index) in data.daily"
              :key="day.day"
              class="stats-chart-column"
            >
              <button
                type="button"
                class="stats-bar-button"
                :aria-pressed="selectedIndex === index"
                :aria-label="`${dayLabel(day.day)}，${formatListeningTime(day.listenedSeconds)}，${day.playCount} 次播放`"
                @click="selectedIndex = index"
                @focus="selectedIndex = index"
              >
                <span
                  class="stats-bar"
                  :class="{ 'stats-bar--empty': day.listenedSeconds === 0 }"
                  :style="{
                    height: `${Math.max(day.listenedSeconds ? 3 : 1, (day.listenedSeconds / chartMaximum) * 100)}%`,
                  }"
                ></span>
              </button>
              <span
                class="stats-chart-date"
                :class="{ 'stats-chart-date--hidden': !showDate(index) }"
                >{{ Number(day.day.slice(5, 7)) }}/{{
                  Number(day.day.slice(8, 10))
                }}</span
              >
            </div>
          </div>
        </div>

        <section class="stats-songs" aria-labelledby="stats-songs-title">
          <div class="stats-section-heading">
            <h2 id="stats-songs-title">常听歌曲</h2>
            <p>按收听时长排序，最多 10 首</p>
          </div>
          <ol class="stats-song-list">
            <li
              v-for="(song, index) in data.topSongs"
              :key="song.songId"
              class="stats-song"
            >
              <span class="stats-rank">{{ index + 1 }}</span>
              <button
                class="stats-song-play"
                type="button"
                :disabled="playingId !== null"
                :aria-label="`播放 ${song.songName}`"
                @click="playSong(song)"
              >
                <img
                  :src="song.coverUrl || defaultAlbum"
                  alt=""
                  loading="lazy"
                  @error="
                    ($event.target as HTMLImageElement).src = defaultAlbum
                  "
                />
                <icon-ri:play-fill class="stats-play-icon" />
              </button>
              <div class="stats-song-info">
                <span>{{ song.songName }}</span
                ><small>{{ song.artistName || '未知歌手' }}</small>
              </div>
              <span class="stats-song-time">{{
                formatListeningTime(song.listenedSeconds)
              }}</span>
              <span class="stats-song-count">{{ song.playCount }} 次</span>
            </li>
          </ol>
        </section>
      </template>
      <footer class="stats-explanation">
        <p>
          播放满 5
          秒计一次，短歌听到一半计一次。时长只记录实际收听，暂停和拖动不计入。
        </p>
        <p>
          统计从本功能启用后开始记录，仅包含登录期间的收听；最近播放记录与听歌统计分别保存。
        </p>
      </footer>
    </template>
    <AuthTabs v-model="authOpen" />
  </section>
</template>

<style scoped>
.listening-stats {
  max-width: 1160px;
  margin: 0 auto;
  padding: 28px 32px 40px;
  color: hsl(var(--foreground));
}
.stats-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 30px;
}
.stats-header h1 {
  margin: 0;
  font-size: 26px;
  font-weight: 650;
  letter-spacing: -0.5px;
}
.stats-subtitle {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 14px;
  margin-top: 8px;
  color: hsl(var(--muted-foreground));
  font-size: 12px;
}
.stats-controls {
  display: flex;
  align-items: center;
  gap: 10px;
  padding-top: 2px;
}
.stats-periods {
  display: flex;
  padding: 3px;
  border: 1px solid hsl(var(--input));
  border-radius: 9px;
}
.stats-periods button {
  padding: 7px 13px;
  border-radius: 6px;
  color: hsl(var(--muted-foreground));
  font-size: 13px;
  white-space: nowrap;
}
.stats-periods button[aria-pressed='true'] {
  background: var(--primary);
  color: white;
}
.stats-refresh {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  border: 1px solid hsl(var(--input));
  border-radius: 8px;
}
.stats-refresh:disabled {
  opacity: 0.45;
  cursor: wait;
}
.listening-stats button:focus-visible,
.stats-primary-link:focus-visible {
  outline: 2px solid var(--primary);
  outline-offset: 3px;
}
.stats-overview {
  display: grid;
  grid-template-columns: 1.4fr repeat(3, 1fr);
  gap: 20px;
  padding: 6px 0 30px;
  border-bottom: 1px solid hsl(var(--input));
}
.stats-overview dt {
  color: hsl(var(--muted-foreground));
  font-size: 13px;
}
.stats-overview dd {
  display: flex;
  align-items: baseline;
  gap: 8px;
  margin-top: 10px;
  font-size: clamp(24px, 3vw, 36px);
  line-height: 1.2;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.stats-overview dd span {
  color: hsl(var(--muted-foreground));
  font-size: 12px;
  font-weight: 400;
}
.stats-duration dd {
  color: var(--primary);
}
.stats-duration small {
  display: block;
  margin-top: 8px;
  color: hsl(var(--muted-foreground));
  font-size: 11px;
}
.stats-trend {
  margin-top: 30px;
  padding: 22px 24px 16px;
  border-radius: 12px;
  background: var(--card);
}
.stats-section-heading {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
}
.stats-section-heading h2 {
  margin: 0;
  font-size: 17px;
  font-weight: 600;
}
.stats-section-heading p {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 6px 12px;
  margin: 0;
  color: hsl(var(--muted-foreground));
  font-size: 12px;
}
.stats-section-heading strong {
  color: hsl(var(--foreground));
  font-weight: 500;
}
.stats-chart {
  display: flex;
  gap: clamp(3px, 0.8vw, 10px);
  margin-top: 24px;
  padding-top: 4px;
}
.stats-chart-column {
  display: flex;
  flex-direction: column;
  align-items: center;
  flex: 1 1 0;
  min-width: 0;
}
.stats-bar-button {
  display: flex;
  align-items: flex-end;
  justify-content: center;
  width: 100%;
  height: 156px;
  padding: 0 12%;
  border-bottom: 1px solid hsl(var(--input));
}
.stats-bar {
  width: 100%;
  max-width: 44px;
  border-radius: 4px 4px 0 0;
  background: var(--primary);
  opacity: 0.4;
}
.stats-bar-button[aria-pressed='true'] .stats-bar,
.stats-bar-button:hover .stats-bar {
  opacity: 1;
}
.stats-bar--empty {
  min-height: 2px;
  background: hsl(var(--muted-foreground));
}
.stats-chart-date {
  margin-top: 10px;
  color: hsl(var(--muted-foreground));
  font-size: 10px;
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}
.stats-chart-date--hidden {
  visibility: hidden;
}
.stats-songs {
  margin-top: 32px;
}
.stats-song-list {
  margin-top: 16px;
  padding: 0;
  list-style: none;
}
.stats-song {
  display: grid;
  grid-template-columns: 22px 42px minmax(0, 1fr) auto 60px;
  align-items: center;
  gap: 14px;
  padding: 12px 2px;
  border-bottom: 1px solid hsl(var(--input));
}
.stats-rank {
  color: hsl(var(--muted-foreground));
  font-size: 13px;
  font-variant-numeric: tabular-nums;
}
.stats-song-play {
  position: relative;
  width: 42px;
  height: 42px;
  border-radius: 7px;
  overflow: hidden;
}
.stats-song-play img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.stats-play-icon {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  padding: 11px;
  background: rgb(0 0 0 / 0.4);
  color: white;
  opacity: 0;
}
.stats-song-play:hover .stats-play-icon,
.stats-song-play:focus-visible .stats-play-icon {
  opacity: 1;
}
.stats-song-info {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}
.stats-song-info span,
.stats-song-info small {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.stats-song-info span {
  font-size: 14px;
}
.stats-song-info small {
  color: hsl(var(--muted-foreground));
  font-size: 12px;
}
.stats-song-time,
.stats-song-count {
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.stats-song-count {
  text-align: right;
  color: hsl(var(--muted-foreground));
}
.stats-explanation {
  margin-top: 28px;
  color: hsl(var(--muted-foreground));
  font-size: 12px;
  line-height: 1.8;
}
.stats-placeholder {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 18px;
  padding: 80px 20px;
  color: hsl(var(--muted-foreground));
}
.stats-empty-note {
  margin-bottom: 18px;
  color: hsl(var(--muted-foreground));
  font-size: 13px;
}
.stats-primary-link {
  display: inline-block;
  padding: 10px 20px;
  border-radius: 8px;
  background: var(--primary);
  color: white;
  font-size: 14px;
}
@media (max-width: 768px) {
  .listening-stats {
    padding: 22px 16px 28px;
  }
  .stats-header {
    flex-direction: column;
    gap: 16px;
    margin-bottom: 24px;
  }
  .stats-header h1 {
    font-size: 24px;
  }
  .stats-overview {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 24px 20px;
    padding-bottom: 24px;
  }
  .stats-overview dd {
    font-size: 30px;
  }
  .stats-trend {
    padding: 18px 12px 14px;
  }
  .stats-bar-button {
    height: 125px;
    padding: 0 8%;
  }
  .stats-song {
    grid-template-columns: 16px 38px minmax(0, 1fr) auto;
    gap: 9px;
  }
  .stats-song-play {
    width: 38px;
    height: 38px;
  }
  .stats-song-count {
    display: none;
  }
  .stats-section-heading p {
    font-size: 11px;
  }
}
</style>
