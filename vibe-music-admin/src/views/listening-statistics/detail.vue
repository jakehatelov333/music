<script setup lang="ts">
import { computed, nextTick, ref, watch } from "vue";
import { useWindowSize } from "@vueuse/core";
import { useDark } from "@pureadmin/utils";
import { useECharts } from "@/plugins/echarts";
import type { ListeningDetail, ListeningUser } from "@/api/listeningStatistics";
import { formatListeningTime } from "./useListeningStatistics";

const props = defineProps<{
  user: ListeningUser;
  detail: ListeningDetail | null;
  loading: boolean;
  error: string;
}>();
const emit = defineEmits<{ close: []; retry: [] }>();
const { width } = useWindowSize();
const { isDark } = useDark();
const theme = computed(() => (isDark.value ? "dark" : "light"));
const chartRef = ref<HTMLElement>();
const { setOptions } = useECharts(chartRef, { theme });
const statistics = computed(() => props.detail?.statistics);

async function renderChart() {
  await nextTick();
  const daily = statistics.value?.daily;
  if (!daily || props.loading || props.error) return;
  setOptions({
    tooltip: {
      trigger: "axis",
      valueFormatter: value => formatListeningTime(Number(value) * 60)
    },
    grid: { left: 42, right: 16, top: 24, bottom: 30 },
    xAxis: {
      type: "category",
      boundaryGap: false,
      data: daily.map(day => day.day.slice(5)),
      axisLabel: { fontSize: 11 }
    },
    yAxis: {
      type: "value",
      name: "分钟",
      minInterval: 1,
      splitLine: { lineStyle: { type: "dashed", opacity: 0.4 } }
    },
    series: [
      {
        name: "听歌时长",
        type: "line",
        symbolSize: 5,
        itemStyle: { color: "#409eff" },
        areaStyle: { opacity: 0.08 },
        data: daily.map(day => Number((day.listenedSeconds / 60).toFixed(2)))
      }
    ]
  });
}
watch(() => [props.detail, props.loading], renderChart, { immediate: true });
</script>

<template>
  <el-drawer
    :model-value="true"
    :size="width < 600 ? '100%' : '560px'"
    title="用户听歌详情"
    destroy-on-close
    @update:model-value="value => !value && emit('close')"
    @opened="renderChart"
  >
    <div class="listening-detail">
      <div class="profile">
        <el-avatar :size="44" :src="user.userAvatar || undefined">{{
          user.username.slice(0, 1)
        }}</el-avatar>
        <div>
          <h2>{{ user.username }}</h2>
          <p class="secondary">ID: {{ user.userId }}</p>
        </div>
      </div>
      <el-skeleton
        v-if="loading"
        :rows="12"
        animated
        aria-label="正在加载用户听歌详情"
      />
      <div v-else-if="error" class="error-state" role="alert">
        <el-alert :title="error" type="error" :closable="false" show-icon />
        <el-button @click="emit('retry')">重新加载</el-button>
      </div>
      <template v-else-if="statistics && detail">
        <p class="period">
          近 {{ statistics.days }} 天：{{ statistics.startDate }} 至
          {{ statistics.endDate }}（北京时间）
        </p>
        <div class="summary">
          <div>
            <p class="secondary">听歌时长</p>
            <strong>{{
              formatListeningTime(statistics.overview.listenedSeconds)
            }}</strong>
          </div>
          <div>
            <p class="secondary">有效播放</p>
            <strong
              >{{ statistics.overview.playCount.toLocaleString() }}
              <small>次</small></strong
            >
          </div>
        </div>
        <p class="secondary summary-note">
          {{ statistics.overview.songCount }} 首歌曲，{{
            statistics.overview.activeDays
          }}
          天有收听
        </p>
        <p class="secondary last-listened">
          周期内最近听歌：{{ detail.user.lastListenedAt || "暂无记录" }}
        </p>

        <template
          v-if="
            statistics.overview.listenedSeconds > 0 ||
            statistics.overview.playCount > 0
          "
        >
          <h3>每日听歌时长</h3>
          <div
            ref="chartRef"
            class="trend-chart"
            role="img"
            aria-label="选定周期每日听歌时长折线图，详细数值可在下方展开查看"
          />
          <details class="daily-data">
            <summary>查看每日数据</summary>
            <table>
              <thead>
                <tr>
                  <th>日期</th>
                  <th>听歌时长</th>
                  <th>有效播放</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="day in statistics.daily" :key="day.day">
                  <td>{{ day.day }}</td>
                  <td>{{ formatListeningTime(day.listenedSeconds) }}</td>
                  <td>{{ day.playCount }} 次</td>
                </tr>
              </tbody>
            </table>
          </details>
          <div class="section-heading">
            <h3>常听歌曲</h3>
            <span class="secondary">按听歌时长 · 前 10 首</span>
          </div>
          <el-table
            :data="statistics.topSongs"
            size="small"
            empty-text="暂无常听歌曲"
          >
            <el-table-column type="index" label="#" width="36" />
            <el-table-column label="歌曲" min-width="150"
              ><template #default="{ row }"
                ><div>{{ row.songName }}</div>
                <div class="secondary">
                  {{ row.artistName || "未知歌手" }}
                </div></template
              ></el-table-column
            >
            <el-table-column label="听歌时长" width="128" align="right"
              ><template #default="{ row }">{{
                formatListeningTime(row.listenedSeconds)
              }}</template></el-table-column
            >
            <el-table-column
              prop="playCount"
              label="播放"
              width="60"
              align="right"
            />
          </el-table>
          <div class="section-heading">
            <h3>常听歌手</h3>
            <span class="secondary">按听歌时长 · 前 5 位</span>
          </div>
          <div v-if="detail.topArtists.length" class="artist-list">
            <div
              v-for="artist in detail.topArtists"
              :key="artist.artistId"
              class="artist"
            >
              <span>{{ artist.artistName }}</span
              ><span class="secondary"
                >{{ formatListeningTime(artist.listenedSeconds) }} /
                {{ artist.playCount }} 次</span
              >
            </div>
          </div>
          <el-empty
            v-else
            description="暂无可关联的歌手记录"
            :image-size="60"
          />
          <p class="secondary artist-note">
            合作歌曲分别计入每位歌手，歌手时长不作相加。
          </p>
        </template>
        <el-empty
          v-else
          description="该用户在此期间暂无听歌记录"
          :image-size="90"
        />
      </template>
    </div>
  </el-drawer>
</template>

<style scoped lang="scss">
.listening-detail {
  color: var(--el-text-color-primary);
}
.profile {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-bottom: 22px;
  h2 {
    margin: 0;
    font-size: 18px;
    font-weight: 600;
    overflow-wrap: anywhere;
  }
}
.secondary {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
p {
  margin: 0;
}
.period {
  margin-bottom: 14px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.summary {
  display: grid;
  grid-template-columns: minmax(0, 1.4fr) minmax(0, 1fr);
  gap: 14px;
  padding: 18px;
  background: var(--el-fill-color-light);
  border-radius: 5px;
  strong {
    display: block;
    margin-top: 8px;
    font-size: 20px;
    font-weight: 600;
    font-variant-numeric: tabular-nums;
  }
  small {
    font-size: 12px;
    font-weight: 400;
  }
}
.summary-note {
  margin-top: 10px;
}
.last-listened {
  margin: 7px 0 26px;
}
h3 {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
}
.trend-chart {
  width: 100%;
  height: 205px;
}
.daily-data {
  margin: 0 0 24px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  summary {
    cursor: pointer;
    width: fit-content;
  }
  table {
    width: 100%;
    margin-top: 12px;
    text-align: left;
    border-collapse: collapse;
    font-variant-numeric: tabular-nums;
  }
  th,
  td {
    padding: 8px 4px;
    border-bottom: 1px solid var(--el-border-color-lighter);
  }
}
.section-heading {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  justify-content: space-between;
  margin: 24px 0 13px;
}
.artist-list {
  display: grid;
  gap: 12px;
}
.artist {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 14px;
  justify-content: space-between;
  font-size: 13px;
}
.artist-note {
  margin-top: 14px;
}
.error-state {
  display: grid;
  gap: 16px;
  justify-items: start;
}
@media (max-width: 420px) {
  .summary {
    padding: 13px;
    strong {
      font-size: 16px;
    }
  }
}
</style>
