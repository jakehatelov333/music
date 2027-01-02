import { onScopeDispose, reactive, ref, watch } from "vue";
import {
  getListeningDetail,
  getListeningUsers,
  type ListeningDetail,
  type ListeningQuery,
  type ListeningUser,
  type ListeningUsers
} from "@/api/listeningStatistics";

export function formatListeningTime(seconds: number): string {
  const value = Math.max(0, Math.floor(seconds));
  if (value < 60) return value + " 秒";
  if (value < 3600) {
    return (
      Math.floor(value / 60) +
      " 分钟" +
      (value % 60 ? " " + (value % 60) + " 秒" : "")
    );
  }
  return (
    Math.floor(value / 3600) +
    " 小时 " +
    Math.floor((value % 3600) / 60) +
    " 分钟"
  );
}

function errorMessage(error: unknown): string {
  const status = (error as { response?: { status?: number } })?.response
    ?.status;
  if (status === 401) return "登录已过期，请重新登录";
  if (status === 403) return "需要管理员权限才能查看用户听歌统计";
  if (status === 404) return "用户不存在，可能已被删除";
  return "听歌统计加载失败，请稍后重试";
}

/** Abort plus request identity: even a late response that ignores abort cannot replace current data. */
export function useListeningStatistics(
  api = { users: getListeningUsers, detail: getListeningDetail }
) {
  const query = reactive<ListeningQuery>({
    days: 7,
    keyword: "",
    sort: "time",
    pageNum: 1,
    pageSize: 20
  });
  const users = ref<ListeningUsers | null>(null);
  const loading = ref(false);
  const error = ref("");
  const selectedUser = ref<ListeningUser | null>(null);
  const detail = ref<ListeningDetail | null>(null);
  const detailLoading = ref(false);
  const detailError = ref("");
  let listRequest: AbortController | undefined;
  let detailRequest: AbortController | undefined;
  let disposed = false;

  async function loadUsers() {
    listRequest?.abort();
    const request = new AbortController();
    listRequest = request;
    loading.value = true;
    error.value = "";
    users.value = null;
    try {
      const result = await api.users({ ...query }, request.signal);
      if (disposed || request !== listRequest || request.signal.aborted) return;
      if (result.code !== 0 || !result.data) throw new Error("Business error");
      // A deletion can make the last page disappear while this page is open.
      if (
        !result.data.items.length &&
        result.data.total > 0 &&
        query.pageNum > 1
      ) {
        query.pageNum = Math.ceil(result.data.total / query.pageSize);
        return;
      }
      users.value = result.data;
    } catch (cause) {
      if (!disposed && request === listRequest && !request.signal.aborted)
        error.value = errorMessage(cause);
    } finally {
      if (!disposed && request === listRequest) loading.value = false;
    }
  }

  function closeDetail() {
    detailRequest?.abort();
    detailRequest = undefined;
    selectedUser.value = null;
    detail.value = null;
    detailLoading.value = false;
    detailError.value = "";
  }

  async function loadDetail() {
    if (!selectedUser.value) return;
    detailRequest?.abort();
    const request = new AbortController();
    detailRequest = request;
    const userId = selectedUser.value.userId;
    detail.value = null;
    detailError.value = "";
    detailLoading.value = true;
    try {
      const result = await api.detail(userId, query.days, request.signal);
      if (disposed || request !== detailRequest || request.signal.aborted)
        return;
      if (result.code !== 0 || !result.data) throw new Error("Business error");
      detail.value = result.data;
    } catch (cause) {
      if (!disposed && request === detailRequest && !request.signal.aborted)
        detailError.value = errorMessage(cause);
    } finally {
      if (!disposed && request === detailRequest) detailLoading.value = false;
    }
  }

  function openDetail(user: ListeningUser) {
    selectedUser.value = user;
    void loadDetail();
  }

  function search(keyword: string) {
    const next = keyword.trim();
    if (next === query.keyword && query.pageNum === 1) void loadUsers();
    else {
      query.keyword = next;
      query.pageNum = 1;
    }
  }

  watch(
    () => [query.days, query.keyword, query.sort, query.pageSize],
    () => {
      query.pageNum = 1;
      closeDetail();
    },
    { flush: "sync" }
  );
  watch(() => ({ ...query }), loadUsers, { immediate: true });
  onScopeDispose(() => {
    disposed = true;
    listRequest?.abort();
    closeDetail();
  });

  return {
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
  };
}
