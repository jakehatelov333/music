package cn.edu.seig.vibemusic.mapper;

import cn.edu.seig.vibemusic.model.vo.AdminListeningStatisticsVO.Artist;
import cn.edu.seig.vibemusic.model.vo.AdminListeningStatisticsVO.UserSummary;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface AdminListeningStatisticsMapper {
    String FILTER = """
            <if test="keywordLike != null">
                WHERE (u.username LIKE #{keywordLike} ESCAPE '!'
                    <if test="keywordId != null">OR u.id = #{keywordId}</if>)
            </if>
            """;
    String SUMMARY = """
            SELECT u.id AS userId, u.username, u.user_avatar AS userAvatar,
                COALESCE(SUM(h.listened_seconds), 0) AS listenedSeconds,
                COALESCE(SUM(h.effective_play), 0) AS playCount,
                MAX(h.updated_at) AS lastListenedAt
            FROM tb_user u LEFT JOIN tb_listening_session h ON h.user_id = u.id
                AND h.listen_date >= #{start} AND h.listen_date &lt; #{end}
            """;
    String GROUP_USERS = " GROUP BY u.id, u.username, u.user_avatar ";

    @Select("<script>SELECT COUNT(*) FROM tb_user u " + FILTER + "</script>")
    long countUsers(@Param("keywordLike") String keywordLike, @Param("keywordId") Long keywordId);

    @Select("<script>" + SUMMARY + FILTER + GROUP_USERS + """
            ORDER BY
            <choose>
                <when test="sort == 'plays'">playCount DESC, listenedSeconds DESC,</when>
                <when test="sort == 'recent'">lastListenedAt DESC,</when>
                <otherwise>listenedSeconds DESC, playCount DESC,</otherwise>
            </choose>
            u.id ASC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<UserSummary> users(@Param("keywordLike") String keywordLike, @Param("keywordId") Long keywordId,
                            @Param("start") LocalDate start, @Param("end") LocalDate end,
                            @Param("sort") String sort, @Param("limit") int limit, @Param("offset") long offset);

    @Select("<script>" + SUMMARY + " WHERE u.id = #{userId} " + GROUP_USERS + "</script>")
    UserSummary summary(@Param("userId") long userId, @Param("start") LocalDate start,
                        @Param("end") LocalDate end);

    /** Aggregate before joining artists so collaborations never multiply user/song totals. */
    @Select("""
            SELECT a.id AS artistId, a.name AS artistName,
                SUM(h.listenedSeconds) AS listenedSeconds, SUM(h.playCount) AS playCount
            FROM (
                SELECT song_id, SUM(listened_seconds) AS listenedSeconds, SUM(effective_play) AS playCount
                FROM tb_listening_session
                WHERE user_id = #{userId} AND listen_date >= #{start} AND listen_date < #{end}
                GROUP BY song_id
            ) h
            JOIN tb_song s ON s.id = h.song_id
            LEFT JOIN tb_song_artist sa ON sa.song_id = s.id
            JOIN tb_artist a ON a.id = COALESCE(sa.artist_id, s.artist_id)
            GROUP BY a.id, a.name
            ORDER BY listenedSeconds DESC, playCount DESC, a.id ASC
            LIMIT 5
            """)
    List<Artist> topArtists(@Param("userId") long userId, @Param("start") LocalDate start,
                            @Param("end") LocalDate end);
}
