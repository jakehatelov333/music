package cn.edu.seig.vibemusic.playhistory;

import cn.edu.seig.vibemusic.constant.JwtClaimsConstant;
import cn.edu.seig.vibemusic.mapper.ListeningStatisticsMapper;
import cn.edu.seig.vibemusic.mapper.SongMapper;
import cn.edu.seig.vibemusic.model.dto.ListeningRecordDTO;
import cn.edu.seig.vibemusic.service.ListeningStatisticsService;
import cn.edu.seig.vibemusic.util.ThreadLocalUtil;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Real mapper SQL and H2/MySQL mode. No running services or playback data required. */
class ListeningStatisticsServiceTest {
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 1);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-31T16:30:00Z"), ZoneOffset.UTC);
    private JdbcTemplate jdbc;
    private ListeningStatisticsService service;

    @BeforeEach
    void setup() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:listening_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE tb_user(id BIGINT PRIMARY KEY)");
        jdbc.execute("CREATE TABLE tb_album(id BIGINT PRIMARY KEY, name VARCHAR(255))");
        jdbc.execute("CREATE TABLE tb_song(id BIGINT PRIMARY KEY, name VARCHAR(255), album VARCHAR(255), "
                + "album_id BIGINT, artist_id BIGINT, artist_names VARCHAR(512), style VARCHAR(64), duration VARCHAR(20), "
                + "cover_url VARCHAR(255), audio_url VARCHAR(255), release_time DATE, disc_number INT, track_number INT, "
                + "lyric CLOB, lyric_source VARCHAR(32), lyric_status INT, lyric_updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE tb_listening_session(user_id BIGINT NOT NULL, listen_date DATE NOT NULL, "
                + "play_id VARCHAR(64) NOT NULL, song_id BIGINT NOT NULL, listened_seconds INT NOT NULL DEFAULT 0, "
                + "effective_play TINYINT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL, "
                + "PRIMARY KEY(user_id, listen_date, play_id), "
                + "FOREIGN KEY(user_id) REFERENCES tb_user(id) ON DELETE CASCADE, "
                + "FOREIGN KEY(song_id) REFERENCES tb_song(id) ON DELETE CASCADE, "
                + "CHECK(listened_seconds BETWEEN 0 AND 86400), CHECK(effective_play IN (0, 1)))");
        jdbc.update("INSERT INTO tb_user VALUES (1), (2)");
        jdbc.update("INSERT INTO tb_album VALUES (1, '测试专辑')");
        for (long id = 10; id < 23; id++) {
            jdbc.update("INSERT INTO tb_song(id, name, album_id, artist_names, duration, audio_url) VALUES (?, ?, 1, '测试歌手', '180', ?)",
                    id, "测试歌曲" + id, "/media/test/" + id + ".mp3");
        }
        var configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(ListeningStatisticsMapper.class);
        configuration.addMapper(SongMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(source);
        factory.setConfiguration(configuration);
        var session = new SqlSessionTemplate(factory.getObject());
        service = new ListeningStatisticsService(session.getMapper(ListeningStatisticsMapper.class),
                session.getMapper(SongMapper.class), CLOCK);
        login(1);
    }

    @AfterEach
    void cleanup() { ThreadLocalUtil.remove(); }

    private static void login(long id) {
        ThreadLocalUtil.set(Map.of(JwtClaimsConstant.USER_ID, id, JwtClaimsConstant.ROLE, "ROLE_USER"));
    }

    private static ListeningRecordDTO snapshot(long song, String play, LocalDate date, int seconds, boolean effective) {
        var input = new ListeningRecordDTO();
        input.setSongId(song); input.setPlayId(play); input.setListenDate(date);
        input.setListenedSeconds(seconds); input.setEffectivePlay(effective);
        return input;
    }

    private void seed(long user, long song, String play, LocalDate date, int seconds, int effective) {
        jdbc.update("INSERT INTO tb_listening_session VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)",
                user, date, play, song, seconds, effective);
    }

    @Test
    void emptyStatisticsHaveExplicitZeroesAndEveryCalendarDay() {
        var result = service.statistics(7);
        assertThat(result.timeZone()).isEqualTo("Asia/Shanghai");
        assertThat(result.startDate()).isEqualTo(TODAY.minusDays(6));
        assertThat(result.endDate()).isEqualTo(TODAY);
        assertThat(result.daily()).hasSize(7);
        assertThat(result.daily()).allSatisfy(day -> {
            assertThat(day.getListenedSeconds()).isZero();
            assertThat(day.getPlayCount()).isZero();
        });
        assertThat(result.overview().getSongCount()).isZero();
        assertThat(result.overview().getListenedSeconds()).isZero();
        assertThat(result.topSongs()).isEmpty();
    }

    @Test
    void duplicatesOlderSnapshotsAndDifferentAttemptsAggregateWithoutDoubleCounting() {
        service.record(snapshot(10, "first", TODAY, 5, true));
        service.record(snapshot(10, "first", TODAY, 65, true));
        service.record(snapshot(10, "first", TODAY, 65, true));
        service.record(snapshot(10, "first", TODAY, 20, false));
        service.record(snapshot(10, "second", TODAY, 15, true));
        service.record(snapshot(11, "third", TODAY, 2, false));
        var result = service.statistics(7);
        assertThat(result.overview().getListenedSeconds()).isEqualTo(82);
        assertThat(result.overview().getPlayCount()).isEqualTo(2);
        assertThat(result.overview().getSongCount()).isEqualTo(2);
        assertThat(result.overview().getActiveDays()).isEqualTo(1);
        assertThat(result.daily().get(6).getListenedSeconds()).isEqualTo(82);
        assertThat(result.topSongs().get(0).getSongId()).isEqualTo(10);
        assertThat(result.topSongs().get(0).getListenedSeconds()).isEqualTo(80);
        assertThat(result.topSongs().get(0).getAlbum()).isEqualTo("测试专辑");
    }

    @Test
    void samePlaybackIdIsIsolatedAcrossUsersAndCrossDaySegments() {
        service.record(snapshot(10, "same", TODAY.minusDays(1), 10, true));
        service.record(snapshot(10, "same", TODAY, 20, false));
        login(2);
        service.record(snapshot(11, "same", TODAY, 100, true));
        assertThat(service.statistics(7).overview().getListenedSeconds()).isEqualTo(100);
        login(1);
        var result = service.statistics(7);
        assertThat(result.overview().getListenedSeconds()).isEqualTo(30);
        assertThat(result.overview().getPlayCount()).isEqualTo(1);
        assertThat(result.overview().getActiveDays()).isEqualTo(2);
        assertThat(result.topSongs()).extracting(song -> song.getSongId()).containsExactly(10L);
    }

    @Test
    void dateWindowsIncludeStartAndTodayButExcludeEarlierAndFutureRows() {
        seed(1, 10, "start30", TODAY.minusDays(29), 100, 1);
        seed(1, 10, "outside30", TODAY.minusDays(30), 10000, 1);
        seed(1, 11, "outside7", TODAY.minusDays(7), 50, 1);
        seed(1, 11, "start7", TODAY.minusDays(6), 30, 1);
        seed(1, 12, "today", TODAY, 20, 1);
        seed(1, 12, "future", TODAY.plusDays(1), 20000, 1);
        assertThat(service.statistics(7).overview().getListenedSeconds()).isEqualTo(50);
        assertThat(service.statistics(30).overview().getListenedSeconds()).isEqualTo(200);
        assertThat(service.statistics(30).daily()).hasSize(30);
    }

    @Test
    void rankingUsesTimeThenPlayCountAndHasAnExplicitTenSongLimit() {
        for (long song = 10; song < 23; song++) seed(1, song, "song-" + song, TODAY, 30, song == 20 ? 1 : 0);
        var result = service.statistics(30);
        assertThat(result.topSongs()).hasSize(10);
        assertThat(result.topSongs().get(0).getSongId()).isEqualTo(20);
        assertThat(result.topSongs().get(1).getSongId()).isEqualTo(10);
        assertThat(result.overview().getSongCount()).isEqualTo(13);
    }

    @Test
    void concurrentSnapshotsConvergeToTheirMaximumInsteadOfSumming() throws Exception {
        int workers = 8;
        var pool = Executors.newFixedThreadPool(workers);
        var start = new CountDownLatch(1);
        var futures = new ArrayList<Future<?>>();
        try {
            for (int i = 1; i <= workers; i++) {
                final int seconds = i * 10;
                futures.add(pool.submit(() -> {
                    login(1);
                    try {
                        if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("start timeout");
                        service.record(snapshot(10, "concurrent", TODAY, seconds, true));
                    } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new RuntimeException(e); }
                    finally { ThreadLocalUtil.remove(); }
                }));
            }
            start.countDown();
            for (Future<?> future : futures) future.get(10, TimeUnit.SECONDS);
        } finally { pool.shutdownNow(); }
        assertThat(service.statistics(7).overview().getListenedSeconds()).isEqualTo(80);
        assertThat(service.statistics(7).overview().getPlayCount()).isEqualTo(1);
    }

    @Test
    void identityAndInputValidationApplyEvenWhenCalledWithoutMvc() {
        ThreadLocalUtil.remove();
        assertThat(assertThrows(ResponseStatusException.class, () -> service.statistics(7)).getStatusCode().value()).isEqualTo(401);
        assertThat(assertThrows(ResponseStatusException.class, () -> service.record(snapshot(10, "x", TODAY, 5, true))).getStatusCode().value()).isEqualTo(401);
        login(1);
        assertBad(() -> service.statistics(8));
        assertBad(() -> service.statistics(null));
        assertBad(() -> service.record(null));
        assertBad(() -> service.record(snapshot(10, "", TODAY, 5, true)));
        assertBad(() -> service.record(snapshot(10, "x", TODAY.plusDays(1), 5, true)));
        assertBad(() -> service.record(snapshot(10, "x", TODAY.minusDays(2), 5, true)));
        assertBad(() -> service.record(snapshot(10, "x", TODAY, -1, true)));
        assertBad(() -> service.record(snapshot(10, "x", TODAY, 86401, true)));
        assertThat(assertThrows(ResponseStatusException.class, () -> service.record(snapshot(999, "x", TODAY, 5, true))).getStatusCode().value()).isEqualTo(404);
        service.record(snapshot(10, "zero", TODAY, 0, false));
        assertThat(service.statistics(7).overview().getActiveDays()).isZero();
    }

    @Test
    void reusedIdCannotMoveTimeToAnotherSongAndDeletedResourcesCascade() {
        service.record(snapshot(10, "immutable", TODAY, 10, true));
        assertBad(() -> service.record(snapshot(11, "immutable", TODAY, 100, true)));
        jdbc.update("DELETE FROM tb_song WHERE id = 10");
        assertThat(service.statistics(7).overview().getListenedSeconds()).isZero();
        service.record(snapshot(11, "next", TODAY, 20, true));
        jdbc.update("DELETE FROM tb_user WHERE id = 1");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tb_listening_session", Integer.class)).isZero();
    }

    private static void assertBad(Runnable action) {
        assertThat(assertThrows(ResponseStatusException.class, action::run).getStatusCode().value()).isEqualTo(400);
    }
}
