package cn.edu.seig.vibemusic.service;

import cn.edu.seig.vibemusic.mapper.UserFavoriteMapper;
import cn.edu.seig.vibemusic.model.entity.UserFavorite;
import cn.edu.seig.vibemusic.model.vo.SongVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.*;
import org.apache.ibatis.session.*;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.*;
import java.util.stream.LongStream;
import java.lang.management.ManagementFactory;

import static org.junit.jupiter.api.Assertions.*;

/** Real mapper SQL, a large isolated library, and request-local favourite decoration. */
class SongFavoriteStatusTest {
    static UserFavoriteMapper favorites;
    static QueryCounter counter = new QueryCounter();

    @BeforeAll
    static void prepareDatabase() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:favorite_performance;MODE=MySQL;DB_CLOSE_DELAY=-1");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE tb_user_favorite(id BIGINT PRIMARY KEY, user_id BIGINT, type INT, "
                + "song_id BIGINT, playlist_id BIGINT, create_time TIMESTAMP)");
        jdbc.execute("CREATE UNIQUE INDEX uk_favorite_song ON tb_user_favorite(user_id, type, song_id)");
        jdbc.execute("INSERT INTO tb_user_favorite SELECT X,1,0,X,NULL,CURRENT_TIMESTAMP FROM SYSTEM_RANGE(1,10000)");
        jdbc.update("INSERT INTO tb_user_favorite VALUES (10001,2,0,2,NULL,CURRENT_TIMESTAMP),"
                + "(10002,1,1,10001,55,CURRENT_TIMESTAMP)");
        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(UserFavoriteMapper.class);
        configuration.addInterceptor(counter);
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setConfiguration(configuration);
        favorites = new SqlSessionTemplate(Objects.requireNonNull(factory.getObject())).getMapper(UserFavoriteMapper.class);
    }

    @BeforeEach
    void resetCounter() { counter.parameterCounts.clear(); }

    @Test
    void sqlOnlyReturnsDisplayedSongsForTheCurrentUserAndSongType() {
        assertEquals(Set.of(1L, 2L), new HashSet<>(favorites.findFavoriteSongIds(1L, List.of(1L, 2L, 10001L, 50000L))));
        assertEquals(List.of(2L), favorites.findFavoriteSongIds(2L, List.of(1L, 2L)));
        assertTrue(favorites.findFavoriteSongIds(3L, List.of(1L, 2L)).isEmpty());
        assertTrue(favorites.findFavoriteSongIds(null, List.of(1L)).isEmpty());
    }

    @Test
    void emptySqlInputsNeverTurnIntoAnUnboundedLibraryRead() {
        assertTrue(favorites.findFavoriteSongIds(1L, List.of()).isEmpty());
        assertTrue(favorites.findFavoriteSongIds(1L, null).isEmpty());
    }

    @Test
    void decorationResetsOldViewerStateAndSkipsGuestAndEmptyQueries() {
        List<SongVO> songs = songs(1L, 2L, 10001L, 50000L);
        SongFavoriteStatus.apply(songs, 1L, favorites);
        assertEquals(List.of(1, 1, 0, 0), songs.stream().map(SongVO::getLikeStatus).toList());
        SongFavoriteStatus.apply(songs, 2L, favorites);
        assertEquals(List.of(0, 1, 0, 0), songs.stream().map(SongVO::getLikeStatus).toList());
        counter.parameterCounts.clear();
        SongFavoriteStatus.apply(songs, null, favorites);
        SongFavoriteStatus.apply(List.of(), 1L, favorites);
        SongFavoriteStatus.apply(null, 1L, favorites);
        assertEquals(List.of(0, 0, 0, 0), songs.stream().map(SongVO::getLikeStatus).toList());
        assertTrue(counter.parameterCounts.isEmpty());
    }

    @Test
    void largeDetailsUseBoundedBatchesAndRepeatedSongsDoNotExpandTheQuery() {
        List<SongVO> songs = new ArrayList<>(LongStream.rangeClosed(1, 1201).mapToObj(id -> song(id)).toList());
        songs.add(song(1L));
        songs.add(new SongVO());
        SongFavoriteStatus.apply(songs, 1L, favorites);
        assertEquals(List.of(500, 500, 201), counter.parameterCounts);
        assertEquals(1202, songs.stream().filter(song -> song.getLikeStatus() == 1).count());
        assertEquals(0, songs.get(songs.size() - 1).getLikeStatus());
    }

    @Test
    void comparesFullLibraryAndPageMembershipOnTheSameDatabase() {
        List<Long> page = LongStream.rangeClosed(9901, 9920).boxed().toList();
        List<UserFavorite> previous = favorites.selectList(new QueryWrapper<UserFavorite>().eq("user_id", 1L).eq("type", 0));
        List<Long> current = favorites.findFavoriteSongIds(1L, page);
        Set<Long> oldMembership = new HashSet<>();
        previous.forEach(item -> { if (page.contains(item.getSongId())) oldMembership.add(item.getSongId()); });
        assertEquals(oldMembership, new HashSet<>(current));
        assertEquals(10000, previous.size());
        assertEquals(20, current.size());
        long[] before = new long[21], after = new long[21];
        long[] beforeAllocation = new long[21], afterAllocation = new long[21];
        for (int iteration = -5; iteration < before.length; iteration++) {
            // Alternate the order so one implementation does not always run first.
            if (iteration % 2 == 0) {
                Measurement oldRun = measure(() -> favorites.selectList(new QueryWrapper<UserFavorite>().eq("user_id", 1L).eq("type", 0)));
                Measurement newRun = measure(() -> favorites.findFavoriteSongIds(1L, page));
                if (iteration >= 0) { before[iteration] = oldRun.nanos; after[iteration] = newRun.nanos; beforeAllocation[iteration] = oldRun.allocatedBytes; afterAllocation[iteration] = newRun.allocatedBytes; }
            } else {
                Measurement newRun = measure(() -> favorites.findFavoriteSongIds(1L, page));
                Measurement oldRun = measure(() -> favorites.selectList(new QueryWrapper<UserFavorite>().eq("user_id", 1L).eq("type", 0)));
                if (iteration >= 0) { before[iteration] = oldRun.nanos; after[iteration] = newRun.nanos; beforeAllocation[iteration] = oldRun.allocatedBytes; afterAllocation[iteration] = newRun.allocatedBytes; }
            }
        }
        Arrays.sort(before); Arrays.sort(after);
        Arrays.sort(beforeAllocation); Arrays.sort(afterAllocation);
        System.out.printf(Locale.ROOT, "FAVORITE_BENCH rows=10000->20 samples=21 median_ms=%.3f->%.3f p95_ms=%.3f->%.3f (isolated H2; not production latency)%n",
                before[10] / 1e6, after[10] / 1e6, before[19] / 1e6, after[19] / 1e6);
        System.out.printf(Locale.ROOT, "FAVORITE_ALLOCATION median_thread_bytes=%d->%d (-1 means unavailable; excludes retained heap and other threads)%n",
                beforeAllocation[10], afterAllocation[10]);
    }

    private record Measurement(long nanos, long allocatedBytes) {}
    private static Measurement measure(Runnable action) {
        var bean = ManagementFactory.getThreadMXBean();
        com.sun.management.ThreadMXBean allocation = bean instanceof com.sun.management.ThreadMXBean extended
                && extended.isThreadAllocatedMemorySupported() && extended.isThreadAllocatedMemoryEnabled() ? extended : null;
        long thread = Thread.currentThread().getId();
        long bytes = allocation == null ? -1 : allocation.getThreadAllocatedBytes(thread);
        long start = System.nanoTime();
        action.run();
        long elapsed = System.nanoTime() - start;
        return new Measurement(elapsed, allocation == null ? -1 : allocation.getThreadAllocatedBytes(thread) - bytes);
    }
    private static List<SongVO> songs(Long... ids) { return Arrays.stream(ids).map(SongFavoriteStatusTest::song).toList(); }
    private static SongVO song(Long id) { SongVO song = new SongVO(); song.setSongId(id); return song; }

    @Intercepts(@Signature(type = Executor.class, method = "query", args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}))
    public static class QueryCounter implements Interceptor {
        final List<Integer> parameterCounts = new ArrayList<>();
        @Override public Object intercept(Invocation invocation) throws Throwable {
            MappedStatement statement = (MappedStatement) invocation.getArgs()[0];
            if (statement.getId().endsWith(".findFavoriteSongIds"))
                parameterCounts.add(statement.getBoundSql(invocation.getArgs()[1]).getParameterMappings().size() - 1);
            return invocation.proceed();
        }
    }
}
