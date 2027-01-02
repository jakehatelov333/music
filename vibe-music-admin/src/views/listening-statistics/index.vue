<script setup lang="ts">
import { defineAsyncComponent, ref } from "vue";
import { Search, Refresh } from "@element-plus/icons-vue";
import {
  formatListeningTime,
  useListeningStatistics
} from "./useListeningStatistics";

defineOptions({ name: "AdminListeningStatistics" });
const ListeningDetail = defineAsyncComponent(() => import("./detail.vue"));
const keyword = ref("");
const {
  query,
  users,
  loading,
  error,
  selectedUser,
  detail,
  detailLoading,
  detailError,
  loadUsers,
  loadDetail,
  closeDetail,
  openDetail,
  search
} = useListeningStatistics();
</script>

<template>
  <div class="listening-statistics">
    <header class="page-heading">
      <div>
        <h1>听歌统计</h1>
        <p>查看每位用户的听歌时长、播放次数和音乐偏好</p>
      </div>
      <el-radio-group v-model="query.days" aria-label="统计周期"
        ><el-radio-button :value="7">近 7 天</el-radio-button
        ><el-radio-button :value="30">近 30 天</el-radio-button></el-radio-group
      >
    </header>
    <section class="users-panel" aria-label="用户听歌汇总">
      <form class="toolbar" @submit.prevent="search(keyword)">
        <el-input
          v-model="keyword"
          aria-label="搜索用户名或用户 ID"
          placeholder="搜索用户名 / 精确用户 ID"
          clearable
          :maxlength="64"
          class="search-input"
          @clear="search('')"
        />
        <el-button
          type="primary"
          :icon="Search"
          native-type="submit"
          :loading="loading"
          >搜索</el-button
        >
        <label class="sort-label"
          >排序<el-select v-model="query.sort" aria-label="用户排序"
            ><el-option label="听歌时长从高到低" value="time" /><el-option
              label="播放次数从高到低"
              value="plays" /><el-option
              label="最近听歌时间"
              value="recent" /></el-select
        ></label>
        <el-button
          :icon="Refresh"
          aria-label="刷新听歌统计"
          :loading="loading"
          @click="loadUsers"
          >刷新</el-button
        >
      </form>
      <div v-if="error" class="error-state" role="alert">
        <el-alert
          :title="error"
          type="error"
          :closable="false"
          show-icon
        /><el-button @click="loadUsers">重新加载</el-button>
      </div>
      <template v-else>
        <el-table
          v-loading="loading"
          :data="users?.items || []"
          row-key="userId"
          :aria-busy="loading"
          :empty-text="
            loading
              ? '正在加载听歌统计…'
              : query.keyword
                ? '没有匹配的用户，请修改搜索内容'
                : '暂无用户'
          "
          :header-cell-style="{ background: 'var(--el-fill-color-light)' }"
        >
          <el-table-column label="用户" min-width="190"
            ><template #default="{ row }"
              ><div class="user-cell">
                <el-avatar :size="34" :src="row.userAvatar || undefined">{{
                  row.username.slice(0, 1)
                }}</el-avatar>
                <div>
                  <div class="username">{{ row.username }}</div>
                  <div class="user-id">ID: {{ row.userId }}</div>
                </div>
              </div></template
            ></el-table-column
          >
          <el-table-column label="听歌时长" min-width="155" align="right"
            ><template #default="{ row }"
              ><span class="numeric">{{
                formatListeningTime(row.listenedSeconds)
              }}</span></template
            ></el-table-column
          >
          <el-table-column label="有效播放" min-width="110" align="right"
            ><template #default="{ row }"
              ><span class="numeric"
                >{{ row.playCount.toLocaleString() }} 次</span
              ></template
            ></el-table-column
          >
          <el-table-column label="周期内最近听歌" min-width="180"
            ><template #default="{ row }"
              ><span class="last-listened">{{
                row.lastListenedAt || "暂无记录"
              }}</span></template
            ></el-table-column
          >
          <el-table-column label="操作" width="110" fixed="right"
            ><template #default="{ row }"
              ><el-button
                link
                type="primary"
                :aria-label="'查看' + row.username + '的听歌详情'"
                @click="openDetail(row)"
                >查看详情</el-button
              ></template
            ></el-table-column
          >
        </el-table>
        <footer v-if="users" class="table-footer">
          <p class="date-range">
            {{ users.startDate }} 至 {{ users.endDate }}（北京时间）
          </p>
          <el-pagination
            v-model:current-page="query.pageNum"
            v-model:page-size="query.pageSize"
            :total="users.total"
            :page-sizes="[10, 20, 50]"
            :disabled="loading"
            layout="total, sizes, prev, pager, next"
            background
          />
        </footer>
      </template>
    </section>
    <p class="page-note">
      有效播放与听歌时长沿用用户端统计口径；仅包含统计功能启用后采集的数据。
    </p>
    <ListeningDetail
      v-if="selectedUser"
      :user="selectedUser"
      :detail="detail"
      :loading="detailLoading"
      :error="detailError"
      @close="closeDetail"
      @retry="loadDetail"
    />
  </div>
</template>

<style scoped lang="scss">
.listening-statistics {
  color: var(--el-text-color-primary);
}
.page-heading {
  display: flex;
  flex-wrap: wrap;
  gap: 18px;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 20px;
  h1 {
    margin: 0;
    font-size: 22px;
    font-weight: 600;
  }
  p {
    margin: 7px 0 0;
    color: var(--el-text-color-secondary);
    font-size: 13px;
  }
}
.users-panel {
  min-width: 0;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 5px;
}
.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: center;
  padding: 20px;
}
.search-input {
  width: 245px;
  max-width: 100%;
}
.sort-label {
  display: flex;
  gap: 10px;
  align-items: center;
  margin-left: auto;
  color: var(--el-text-color-secondary);
  font-size: 13px;
  .el-select {
    width: 190px;
  }
}
.user-cell {
  display: flex;
  gap: 10px;
  align-items: center;
  padding: 6px 0;
}
.username {
  font-weight: 500;
}
.user-id {
  color: var(--el-text-color-secondary);
  font-size: 11px;
}
.numeric {
  font-variant-numeric: tabular-nums;
}
.last-listened {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.table-footer {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  align-items: center;
  justify-content: space-between;
  padding: 18px 20px;
}
.date-range,
.page-note {
  margin: 0;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.page-note {
  margin-top: 14px;
}
.error-state {
  display: grid;
  gap: 16px;
  justify-items: start;
  padding: 0 20px 24px;
}
@media (max-width: 800px) {
  .sort-label {
    margin-left: 0;
  }
  .toolbar,
  .table-footer {
    padding: 14px;
  }
}
@media (max-width: 500px) {
  .search-input {
    flex: 1;
    min-width: 140px;
  }
  .table-footer {
    :deep(.el-pagination) {
      flex-wrap: wrap;
      gap: 10px 0;
    }
  }
}
</style>
