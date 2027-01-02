package cn.edu.seig.vibemusic.model.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Read-only projections: never serialize the user entity or its credentials. */
public final class AdminListeningStatisticsVO {
    private AdminListeningStatisticsVO() {}

    public record Users(int days, @JsonFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
                        @JsonFormat(pattern = "yyyy-MM-dd") LocalDate endDate,
                        String timeZone, long total, List<UserSummary> items) {}

    public record Detail(UserSummary user, ListeningStatisticsVO statistics, List<Artist> topArtists) {}

    @Data
    public static class UserSummary {
        private Long userId;
        private String username;
        private String userAvatar;
        private long listenedSeconds;
        private long playCount;
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        private LocalDateTime lastListenedAt;
    }

    @Data
    public static class Artist {
        private Long artistId;
        private String artistName;
        private long listenedSeconds;
        private long playCount;
    }
}
