package cn.edu.seig.vibemusic.service;

import cn.edu.seig.vibemusic.mapper.ListeningStatisticsMapper;
import cn.edu.seig.vibemusic.mapper.SongMapper;
import cn.edu.seig.vibemusic.model.dto.ListeningRecordDTO;
import cn.edu.seig.vibemusic.model.vo.ListeningStatisticsVO;
import cn.edu.seig.vibemusic.model.vo.ListeningStatisticsVO.Daily;
import cn.edu.seig.vibemusic.security.PlaylistAccessService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ListeningStatisticsService {
    public static final ZoneId STATISTICS_ZONE = ZoneId.of("Asia/Shanghai");
    private final ListeningStatisticsMapper statistics;
    private final SongMapper songs;
    private final Clock clock;

    @Autowired
    public ListeningStatisticsService(ListeningStatisticsMapper statistics, SongMapper songs) {
        this(statistics, songs, Clock.system(STATISTICS_ZONE));
    }

    public ListeningStatisticsService(ListeningStatisticsMapper statistics, SongMapper songs, Clock clock) {
        this.statistics = statistics;
        this.songs = songs;
        this.clock = clock.withZone(STATISTICS_ZONE);
    }

    @Transactional
    public void record(ListeningRecordDTO input) {
        Long userId = PlaylistAccessService.requireUserId();
        LocalDate today = LocalDate.now(clock);
        if (input == null || input.getSongId() == null || input.getSongId() <= 0
                || input.getPlayId() == null || !input.getPlayId().matches("[A-Za-z0-9_-]{1,64}")
                || input.getListenDate() == null || input.getListenDate().isBefore(today.minusDays(1))
                || input.getListenDate().isAfter(today) || input.getListenedSeconds() == null
                || input.getListenedSeconds() < 0 || input.getListenedSeconds() > 86400
                || input.getEffectivePlay() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "收听统计参数无效");
        }
        if (songs.selectById(input.getSongId()) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "歌曲不存在");
        }
        if (input.getListenedSeconds() == 0 && !input.getEffectivePlay()) return;
        LocalDateTime now = LocalDateTime.now(clock);
        int effective = input.getEffectivePlay() ? 1 : 0;
        // A single upsert avoids duplicate-insert/shared-lock upgrades under concurrency.
        // Connector/J found-rows vs affected-rows semantics do not matter: ignore the count.
        statistics.upsertSnapshot(userId, input.getListenDate(), input.getPlayId(),
                input.getSongId(), input.getListenedSeconds(), effective, now);
        Long recordedSong = statistics.snapshotSong(userId, input.getListenDate(), input.getPlayId());
        if (recordedSong != null && !recordedSong.equals(input.getSongId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "同一次播放不能更换歌曲");
        }
    }

    @Transactional(readOnly = true)
    public ListeningStatisticsVO statistics(Integer days) {
        Long userId = PlaylistAccessService.requireUserId();
        return statisticsForUser(userId, dateRange(days));
    }

    /** Internal query shared with the authenticated administrator service. */
    DateRange dateRange(Integer days) {
        if (days == null || (days != 7 && days != 30)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "只支持近 7 天或近 30 天");
        }
        LocalDate today = LocalDate.now(clock);
        return new DateRange(days, today.minusDays(days - 1), today);
    }

    record DateRange(int days, LocalDate start, LocalDate today) {
        LocalDate endExclusive() { return today.plusDays(1); }
    }

    ListeningStatisticsVO statisticsForUser(long userId, DateRange range) {
        int days = range.days();
        LocalDate start = range.start();
        LocalDate end = range.endExclusive();
        var existing = statistics.daily(userId, start, end).stream()
                .collect(Collectors.toMap(Daily::getDay, Function.identity()));
        var daily = new ArrayList<Daily>(days);
        for (LocalDate date = start; date.isBefore(end); date = date.plusDays(1)) {
            Daily value = existing.get(date);
            if (value == null) {
                value = new Daily();
                value.setDay(date);
            }
            daily.add(value);
        }
        return new ListeningStatisticsVO(days, start, range.today(), STATISTICS_ZONE.getId(),
                statistics.overview(userId, start, end), daily, statistics.topSongs(userId, start, end));
    }
}
