package cn.edu.seig.vibemusic.controller;

import cn.edu.seig.vibemusic.model.dto.ListeningRecordDTO;
import cn.edu.seig.vibemusic.model.vo.ListeningStatisticsVO;
import cn.edu.seig.vibemusic.result.Result;
import cn.edu.seig.vibemusic.service.ListeningStatisticsService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Private endpoints: keep them out of both anonymous allowlists. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/play-history")
public class ListeningStatisticsController {
    private final ListeningStatisticsService statistics;

    @PostMapping("/listening")
    public Result<Void> record(@Valid @RequestBody ListeningRecordDTO input) {
        statistics.record(input);
        return Result.success();
    }

    @GetMapping("/statistics")
    public Result<ListeningStatisticsVO> statistics(@RequestParam(defaultValue = "7") Integer days) {
        return Result.success(statistics.statistics(days));
    }
}
