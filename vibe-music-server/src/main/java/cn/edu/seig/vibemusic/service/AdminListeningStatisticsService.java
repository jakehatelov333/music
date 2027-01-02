package cn.edu.seig.vibemusic.service;

import cn.edu.seig.vibemusic.constant.JwtClaimsConstant;
import cn.edu.seig.vibemusic.mapper.AdminListeningStatisticsMapper;
import cn.edu.seig.vibemusic.model.vo.AdminListeningStatisticsVO.Detail;
import cn.edu.seig.vibemusic.model.vo.AdminListeningStatisticsVO.Users;
import cn.edu.seig.vibemusic.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;

@Service
@RequiredArgsConstructor
public class AdminListeningStatisticsService {
    private static final Set<String> SORTS = Set.of("time", "plays", "recent");
    private final AdminListeningStatisticsMapper mapper;
    private final ListeningStatisticsService statistics;

    @Transactional(readOnly = true)
    public Users users(Integer days, String keyword, String sort, Integer pageNum, Integer pageSize) {
        requireAdmin();
        var range = statistics.dateRange(days);
        if (sort == null || !SORTS.contains(sort) || pageNum == null || pageNum < 1
                || pageSize == null || pageSize < 1 || pageSize > 100
                || (keyword != null && keyword.length() > 64)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "搜索、排序或分页参数无效");
        }
        String value = keyword == null ? "" : keyword.trim();
        Long keywordId = null;
        if (value.matches("[0-9]+")) {
            try { keywordId = Long.valueOf(value); } catch (NumberFormatException ignored) { /* Search as username. */ }
        }
        String keywordLike = value.isEmpty() ? null : "%" + value.replace("!", "!!")
                .replace("%", "!%").replace("_", "!_") + "%";
        long total = mapper.countUsers(keywordLike, keywordId);
        long offset = ((long) pageNum - 1) * pageSize;
        var items = mapper.users(keywordLike, keywordId, range.start(), range.endExclusive(), sort, pageSize, offset);
        return new Users(days, range.start(), range.today(), ListeningStatisticsService.STATISTICS_ZONE.getId(), total, items);
    }

    @Transactional(readOnly = true)
    public Detail detail(long userId, Integer days) {
        requireAdmin();
        var range = statistics.dateRange(days);
        if (userId <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "用户 ID 无效");
        var user = mapper.summary(userId, range.start(), range.endExclusive());
        if (user == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "用户不存在");
        return new Detail(user, statistics.statisticsForUser(userId, range),
                mapper.topArtists(userId, range.start(), range.endExclusive()));
    }

    private static void requireAdmin() {
        if (!CurrentUser.isAuthenticated()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        if (!"ROLE_ADMIN".equals(CurrentUser.claims().get(JwtClaimsConstant.ROLE))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "需要管理员权限");
        }
        CurrentUser.requireAdminId();
    }
}
