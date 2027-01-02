package cn.edu.seig.vibemusic.controller;

import cn.edu.seig.vibemusic.model.vo.AdminListeningStatisticsVO.Detail;
import cn.edu.seig.vibemusic.model.vo.AdminListeningStatisticsVO.Users;
import cn.edu.seig.vibemusic.result.Result;
import cn.edu.seig.vibemusic.service.AdminListeningStatisticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Dedicated administrator-only read API; never add these paths to anonymous allowlists. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/admin/listening-statistics")
public class AdminListeningStatisticsController {
    private final AdminListeningStatisticsService statistics;

    @GetMapping("/users")
    public Result<Users> users(@RequestParam(defaultValue = "7") Integer days,
                               @RequestParam(required = false) String keyword,
                               @RequestParam(defaultValue = "time") String sort,
                               @RequestParam(defaultValue = "1") Integer pageNum,
                               @RequestParam(defaultValue = "20") Integer pageSize) {
        return Result.success(statistics.users(days, keyword, sort, pageNum, pageSize));
    }

    @GetMapping("/users/{userId}")
    public Result<Detail> detail(@PathVariable long userId, @RequestParam(defaultValue = "7") Integer days) {
        return Result.success(statistics.detail(userId, days));
    }
}
