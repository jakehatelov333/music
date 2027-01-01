package cn.edu.seig.vibemusic.model.vo;

import lombok.Data;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDate;
import java.util.List;

public record ListeningStatisticsVO(int days, @JsonFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
                                    @JsonFormat(pattern = "yyyy-MM-dd") LocalDate endDate,
                                    String timeZone, Overview overview,
                                    List<Daily> daily, List<Song> topSongs) {
    @Data
    public static class Overview {
        private long listenedSeconds;
        private long playCount;
        private long songCount;
        private long activeDays;
    }

    @Data
    public static class Daily {
        @JsonFormat(pattern = "yyyy-MM-dd")
        private LocalDate day;
        private long listenedSeconds;
        private long playCount;
    }

    @Data
    public static class Song {
        private Long songId;
        private String songName;
        private String artistName;
        private String coverUrl;
        private String audioUrl;
        private String duration;
        private Long albumId;
        private String album;
        private long listenedSeconds;
        private long playCount;
    }
}
