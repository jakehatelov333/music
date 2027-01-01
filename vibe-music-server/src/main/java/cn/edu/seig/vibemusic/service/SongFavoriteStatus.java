package cn.edu.seig.vibemusic.service;

import cn.edu.seig.vibemusic.enumeration.LikeStatusEnum;
import cn.edu.seig.vibemusic.mapper.UserFavoriteMapper;
import cn.edu.seig.vibemusic.model.vo.SongVO;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Request-local favourite decoration; bounded by displayed songs, without shared viewer state. */
public final class SongFavoriteStatus {
    private static final int QUERY_BATCH_SIZE = 500;

    private SongFavoriteStatus() {}

    public static void apply(List<SongVO> songs, Long userId, UserFavoriteMapper favorites) {
        if (songs == null || songs.isEmpty()) return;
        songs.forEach(song -> song.setLikeStatus(LikeStatusEnum.DEFAULT.getId()));
        if (userId == null) return;

        List<Long> songIds = songs.stream().map(SongVO::getSongId)
                .filter(Objects::nonNull).distinct().toList();
        Set<Long> liked = new HashSet<>();
        for (int start = 0; start < songIds.size(); start += QUERY_BATCH_SIZE) {
            liked.addAll(favorites.findFavoriteSongIds(userId,
                    songIds.subList(start, Math.min(start + QUERY_BATCH_SIZE, songIds.size()))));
        }
        songs.forEach(song -> {
            if (liked.contains(song.getSongId())) song.setLikeStatus(LikeStatusEnum.LIKE.getId());
        });
    }
}
