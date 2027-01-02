package cn.edu.seig.vibemusic.playhistory;

import cn.edu.seig.vibemusic.constant.JwtClaimsConstant;
import cn.edu.seig.vibemusic.mapper.AdminListeningStatisticsMapper;
import cn.edu.seig.vibemusic.mapper.ListeningStatisticsMapper;
import cn.edu.seig.vibemusic.mapper.SongMapper;
import cn.edu.seig.vibemusic.model.vo.AdminListeningStatisticsVO.UserSummary;
import cn.edu.seig.vibemusic.service.AdminListeningStatisticsService;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/** Executes the real aggregation and search SQL without touching local business data. */
class AdminListeningStatisticsServiceTest {
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 2);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-01T16:30:00Z"), ZoneOffset.UTC);
    private JdbcTemplate jdbc;
    private AdminListeningStatisticsService service;
    private ListeningStatisticsService personal;

    @BeforeEach
    void setup() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:admin_listening_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE tb_user(id BIGINT PRIMARY KEY, username VARCHAR(64), user_avatar VARCHAR(255))");
        jdbc.execute("CREATE TABLE tb_album(id BIGINT PRIMARY KEY, name VARCHAR(255))");
        jdbc.execute("CREATE TABLE tb_artist(id BIGINT PRIMARY KEY, name VARCHAR(255))");
        jdbc.execute("CREATE TABLE tb_song(id BIGINT PRIMARY KEY, name VARCHAR(255), artist_id BIGINT, "
                + "artist_names VARCHAR(512), cover_url VARCHAR(255), audio_url VARCHAR(255), duration VARCHAR(20), "
                + "album_id BIGINT, album VARCHAR(255))");
        jdbc.execute("CREATE TABLE tb_song_artist(song_id BIGINT, artist_id BIGINT, PRIMARY KEY(song_id, artist_id))");
        jdbc.execute("CREATE TABLE tb_listening_session(user_id BIGINT, listen_date DATE, play_id VARCHAR(64), "
                + "song_id BIGINT, listened_seconds INT, effective_play INT, updated_at TIMESTAMP, "
                + "PRIMARY KEY(user_id, listen_date, play_id))");
        jdbc.update("INSERT INTO tb_user VALUES (1, 'alpha_one', NULL), (2, 'beta', NULL), (3, 'silent', NULL), "
                + "(4, 'alphaXone', NULL), (5, '1001', NULL)");
        jdbc.update("INSERT INTO tb_artist VALUES (100, '歌手甲'), (200, '歌手乙'), (300, '歌手丙')");
        jdbc.update("INSERT INTO tb_song(id,name,artist_id,artist_names) VALUES (10,'合作歌曲',100,'歌手甲 / 歌手乙'), "
                + "(11,'旧单曲',300,'歌手丙')");
        jdbc.update("INSERT INTO tb_song_artist VALUES (10,100), (10,200)");
        var configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(ListeningStatisticsMapper.class);
        configuration.addMapper(AdminListeningStatisticsMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(source); factory.setConfiguration(configuration);
        var session = new SqlSessionTemplate(factory.getObject());
        personal = new ListeningStatisticsService(session.getMapper(ListeningStatisticsMapper.class), mock(SongMapper.class), CLOCK);
        service = new AdminListeningStatisticsService(session.getMapper(AdminListeningStatisticsMapper.class), personal);
        admin();
    }

    @AfterEach
    void cleanup() { ThreadLocalUtil.remove(); }

    private static void admin() {
        ThreadLocalUtil.set(Map.of(JwtClaimsConstant.ADMIN_ID, 90L, JwtClaimsConstant.ROLE, "ROLE_ADMIN"));
    }

    private void seed(long user, long song, String play, int daysAgo, int seconds, int effective) {
        LocalDate date = TODAY.minusDays(daysAgo);
        jdbc.update("INSERT INTO tb_listening_session VALUES (?, ?, ?, ?, ?, ?, ?)",
                user, date, play, song, seconds, effective, date.atTime(12, 30));
    }

    @Test
    void listIncludesUsersWithoutReceiptsAndStableServerPagination() {
        seed(1,10,"a",0,60,1); seed(1,11,"b",1,30,1); seed(2,10,"c",0,70,1);
        var first = service.users(7,null,"time",1,2);
        assertThat(first.total()).isEqualTo(5);
        assertThat(first.startDate()).isEqualTo(TODAY.minusDays(6));
        assertThat(first.endDate()).isEqualTo(TODAY);
        assertThat(first.timeZone()).isEqualTo("Asia/Shanghai");
        assertThat(first.items()).extracting(UserSummary::getUserId).containsExactly(1L,2L);
        assertThat(first.items().get(0).getListenedSeconds()).isEqualTo(90);
        assertThat(first.items().get(0).getPlayCount()).isEqualTo(2);
        var empty = service.users(7,null,"time",2,2).items().get(0);
        assertThat(empty.getUserId()).isEqualTo(3);
        assertThat(empty.getListenedSeconds()).isZero();
        assertThat(empty.getPlayCount()).isZero();
        assertThat(empty.getLastListenedAt()).isNull();
        assertThat(service.users(7,null,"time",99,2).items()).isEmpty();
        assertThat(service.users(7,null,"time",Integer.MAX_VALUE,100).items()).isEmpty();
    }

    @Test
    void sortingUsesSelectedMetricWithoutCollaborationMultiplication() {
        seed(1,10,"a",1,100,1); seed(2,10,"b",0,10,1); seed(2,10,"c",0,10,1);
        assertThat(service.users(7,null,"time",1,20).items().get(0).getUserId()).isEqualTo(1);
        assertThat(service.users(7,null,"plays",1,20).items().get(0).getUserId()).isEqualTo(2);
        assertThat(service.users(7,null,"recent",1,20).items().get(0).getUserId()).isEqualTo(2);
        assertThat(service.users(7,null,"time",1,20).items().get(0).getListenedSeconds()).isEqualTo(100);
    }

    @Test
    void keywordSearchEscapesWildcardsAndMatchesExactNumericIdOrUsername() {
        assertThat(service.users(7,"alpha","time",1,20).total()).isEqualTo(2);
        assertThat(service.users(7,"_","time",1,20).items()).extracting(UserSummary::getUserId).containsExactly(1L);
        assertThat(service.users(7,"%","time",1,20).total()).isZero();
        assertThat(service.users(7,"' OR 1=1 --","time",1,20).total()).isZero();
        assertThat(service.users(7,"1","time",1,20).items()).extracting(UserSummary::getUserId).containsExactly(1L,5L);
        assertThat(service.users(7,"  beta  ","time",1,20).items()).extracting(UserSummary::getUserId).containsExactly(2L);
        assertThat(service.users(7,"999999999999999999999999999999","time",1,20).total()).isZero();
    }

    @Test
    void windowsMatchPersonalStatisticsIncludeBeijingTodayAndZeroFill() {
        seed(1,10,"outside",30,9999,1); seed(1,10,"start30",29,90,1);
        seed(1,10,"outside7",7,50,1); seed(1,11,"start7",6,30,1);
        seed(1,10,"today",0,20,1); seed(1,10,"future",-1,9999,1);
        var detail = service.detail(1,7);
        assertThat(detail.user().getListenedSeconds()).isEqualTo(50);
        assertThat(detail.user().getLastListenedAt()).isEqualTo(TODAY.atTime(12,30));
        assertThat(detail.statistics().daily()).hasSize(7);
        assertThat(detail.statistics().daily().get(1).getListenedSeconds()).isZero();
        assertThat(service.detail(1,30).user().getListenedSeconds()).isEqualTo(190);
        assertThat(service.detail(1,30).statistics().daily()).hasSize(30);
        ThreadLocalUtil.set(Map.of(JwtClaimsConstant.USER_ID,1L,JwtClaimsConstant.ROLE,"ROLE_USER"));
        var user = personal.statistics(7);
        assertThat(detail.statistics()).usingRecursiveComparison().isEqualTo(user);
    }

    @Test
    void artistsCreditAllCollaboratorsAndLegacyPrimaryArtistAndUseTimeRanking() {
        seed(1,10,"a",0,60,1); seed(1,11,"b",1,30,1); seed(2,10,"other-user",0,9999,1);
        var detail = service.detail(1,7);
        assertThat(detail.user().getListenedSeconds()).isEqualTo(90);
        assertThat(detail.statistics().overview().getListenedSeconds()).isEqualTo(90);
        assertThat(detail.statistics().topSongs()).extracting(s->s.getSongId()).containsExactly(10L,11L);
        assertThat(detail.topArtists()).extracting(a->a.getArtistId()).containsExactly(100L,200L,300L);
        assertThat(detail.topArtists()).extracting(a->a.getListenedSeconds()).containsExactly(60L,60L,30L);
        assertThat(detail.topArtists()).allSatisfy(a->assertThat(a.getPlayCount()).isEqualTo(1));
    }

    @Test
    void shortListeningCanHaveTimeWithoutAnEffectivePlayAndUnknownArtistsStayAbsent() {
        jdbc.update("INSERT INTO tb_song(id,name,artist_names) VALUES (12,'未关联歌手','未知')");
        seed(1,12,"short",0,2,0);
        var detail=service.detail(1,7);
        assertThat(detail.user().getListenedSeconds()).isEqualTo(2);
        assertThat(detail.user().getPlayCount()).isZero();
        assertThat(detail.statistics().topSongs()).hasSize(1);
        assertThat(detail.topArtists()).isEmpty();
    }

    @Test
    void existingEmptyUsersHaveZeroFilledDetailsMissingUsersReturn404() {
        var empty=service.detail(3,7);
        assertThat(empty.statistics().overview().getListenedSeconds()).isZero();
        assertThat(empty.statistics().daily()).hasSize(7);
        assertThat(empty.statistics().topSongs()).isEmpty();
        assertThat(empty.topArtists()).isEmpty();
        assertStatus(404,()->service.detail(999,7));
    }

    @Test
    void validatesRangesPaginationSearchAndSortBeforeExecutingUnboundedQueries() {
        assertStatus(400,()->service.users(8,null,"time",1,20));
        assertStatus(400,()->service.users(null,null,"time",1,20));
        assertStatus(400,()->service.users(7,null,"time",0,20));
        assertStatus(400,()->service.users(7,null,"time",1,101));
        assertStatus(400,()->service.users(7,null,"time",1,0));
        assertStatus(400,()->service.users(7,"x".repeat(65),"time",1,20));
        for(String sort:List.of("time DESC", "id", "plays; DROP TABLE tb_user")) {
            assertStatus(400,()->service.users(7,null,sort,1,20));
        }
        assertStatus(400,()->service.detail(0,7));
        assertStatus(400,()->service.detail(1,31));
    }

    @Test
    void serviceAlsoRequiresAuthenticatedAdministratorIdentity() {
        ThreadLocalUtil.remove();
        assertStatus(401,()->service.users(7,null,"time",1,20));
        assertStatus(401,()->service.detail(1,7));
        ThreadLocalUtil.set(Map.of(JwtClaimsConstant.USER_ID,1L,JwtClaimsConstant.ADMIN_ID,90L,JwtClaimsConstant.ROLE,"ROLE_USER"));
        assertStatus(403,()->service.detail(1,7));
        ThreadLocalUtil.set(Map.of(JwtClaimsConstant.ROLE,"ROLE_ADMIN"));
        assertStatus(403,()->service.detail(1,7));
    }

    private static void assertStatus(int status, Runnable action) {
        assertThat(assertThrows(ResponseStatusException.class, action::run).getStatusCode().value()).isEqualTo(status);
    }
}
