import { http } from "@/utils/http";

export type ListeningDays = 7 | 30;
export type ListeningSort = "time" | "plays" | "recent";
export interface ListeningUser {
  userId: number;
  username: string;
  userAvatar: string | null;
  listenedSeconds: number;
  playCount: number;
  lastListenedAt: string | null;
}
export interface ListeningDay {
  day: string;
  listenedSeconds: number;
  playCount: number;
}
export interface ListeningSong {
  songId: number;
  songName: string;
  artistName: string | null;
  listenedSeconds: number;
  playCount: number;
}
export interface ListeningArtist {
  artistId: number;
  artistName: string;
  listenedSeconds: number;
  playCount: number;
}
export interface ListeningUsers {
  days: ListeningDays;
  startDate: string;
  endDate: string;
  timeZone: string;
  total: number;
  items: ListeningUser[];
}
export interface ListeningDetail {
  user: ListeningUser;
  statistics: {
    days: ListeningDays;
    startDate: string;
    endDate: string;
    timeZone: string;
    overview: {
      listenedSeconds: number;
      playCount: number;
      songCount: number;
      activeDays: number;
    };
    daily: ListeningDay[];
    topSongs: ListeningSong[];
  };
  topArtists: ListeningArtist[];
}
export interface ListeningQuery {
  days: ListeningDays;
  keyword: string;
  sort: ListeningSort;
  pageNum: number;
  pageSize: number;
}
export interface ListeningResult<T> {
  code: number;
  message: string;
  data: T;
}

export const getListeningUsers = (
  params: ListeningQuery,
  signal?: AbortSignal
) =>
  http.request<ListeningResult<ListeningUsers>>(
    "get",
    "/admin/listening-statistics/users",
    { params, signal }
  );

export const getListeningDetail = (
  userId: number,
  days: ListeningDays,
  signal?: AbortSignal
) =>
  http.request<ListeningResult<ListeningDetail>>(
    "get",
    "/admin/listening-statistics/users/" + userId,
    { params: { days }, signal }
  );
