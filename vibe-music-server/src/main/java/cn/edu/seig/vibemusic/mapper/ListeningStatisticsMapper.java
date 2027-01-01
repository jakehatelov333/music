package cn.edu.seig.vibemusic.mapper;

import cn.edu.seig.vibemusic.model.vo.ListeningStatisticsVO.Daily;
import cn.edu.seig.vibemusic.model.vo.ListeningStatisticsVO.Overview;
import cn.edu.seig.vibemusic.model.vo.ListeningStatisticsVO.Song;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ListeningStatisticsMapper {
    @Insert("""
            INSERT INTO tb_listening_session
                (user_id, listen_date, play_id, song_id, listened_seconds, effective_play, updated_at)
            VALUES (#{userId}, #{date}, #{playId}, #{songId}, #{seconds}, #{effective}, #{now})
            ON DUPLICATE KEY UPDATE
                listened_seconds = CASE WHEN song_id = VALUES(song_id)
                    THEN GREATEST(listened_seconds, VALUES(listened_seconds)) ELSE listened_seconds END,
                effective_play = CASE WHEN song_id = VALUES(song_id)
                    THEN GREATEST(effective_play, VALUES(effective_play)) ELSE effective_play END,
                updated_at = CASE WHEN song_id = VALUES(song_id)
                    THEN GREATEST(updated_at, VALUES(updated_at)) ELSE updated_at END
            """)
    int upsertSnapshot(@Param("userId") Long userId, @Param("date") LocalDate date,
                       @Param("playId") String playId, @Param("songId") Long songId,
                       @Param("seconds") int seconds, @Param("effective") int effective,
                       @Param("now") LocalDateTime now);

    @Select("""
            SELECT song_id FROM tb_listening_session
            WHERE user_id = #{userId} AND listen_date = #{date} AND play_id = #{playId}
            """)
    Long snapshotSong(@Param("userId") Long userId, @Param("date") LocalDate date,
                      @Param("playId") String playId);

    @Select("""
            SELECT COALESCE(SUM(listened_seconds), 0) AS listenedSeconds,
                COALESCE(SUM(effective_play), 0) AS playCount,
                COUNT(DISTINCT song_id) AS songCount, COUNT(DISTINCT listen_date) AS activeDays
            FROM tb_listening_session
            WHERE user_id = #{userId} AND listen_date >= #{start} AND listen_date < #{end}
            """)
    Overview overview(@Param("userId") Long userId, @Param("start") LocalDate start,
                      @Param("end") LocalDate end);

    @Select("""
            SELECT listen_date AS `day`, SUM(listened_seconds) AS listenedSeconds,
                SUM(effective_play) AS playCount
            FROM tb_listening_session
            WHERE user_id = #{userId} AND listen_date >= #{start} AND listen_date < #{end}
            GROUP BY listen_date ORDER BY listen_date
            """)
    List<Daily> daily(@Param("userId") Long userId, @Param("start") LocalDate start,
                      @Param("end") LocalDate end);

    @Select("""
            SELECT s.id AS songId, s.name AS songName, s.artist_names AS artistName,
                s.cover_url AS coverUrl, s.audio_url AS audioUrl, s.duration, s.album_id AS albumId,
                COALESCE(al.name, s.album) AS album, SUM(h.listened_seconds) AS listenedSeconds,
                SUM(h.effective_play) AS playCount
            FROM tb_listening_session h
            JOIN tb_song s ON s.id = h.song_id
            LEFT JOIN tb_album al ON al.id = s.album_id
            WHERE h.user_id = #{userId} AND h.listen_date >= #{start} AND h.listen_date < #{end}
            GROUP BY s.id, s.name, s.artist_names, s.cover_url, s.audio_url, s.duration,
                s.album_id, al.name, s.album
            ORDER BY listenedSeconds DESC, playCount DESC, s.id ASC
            LIMIT 10
            """)
    List<Song> topSongs(@Param("userId") Long userId, @Param("start") LocalDate start,
                        @Param("end") LocalDate end);
}
