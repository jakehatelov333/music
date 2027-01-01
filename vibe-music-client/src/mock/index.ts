// 默认数据
export const trackListData = [
]

export const defaultSong = {
    id: '',
    title: '未选择歌曲',
    artist: '未知歌手',
    album: '',
    url: '',
    duration: 0,
    likeStatus: 0,
    cover: new URL(`@/assets/default_album.jpg`, import.meta.url).href,
}
