package cn.edu.seig.vibemusic.model.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

import java.time.LocalDate;

/** A cumulative snapshot, not an increment. Identity always comes from authentication. */
@Data
public class ListeningRecordDTO {
    @NotNull @Min(1)
    private Long songId;

    @NotNull @Pattern(regexp = "^[A-Za-z0-9_-]{1,64}$")
    private String playId;

    @NotNull
    private LocalDate listenDate;

    @NotNull @Min(0) @Max(86400)
    private Integer listenedSeconds;

    @NotNull
    private Boolean effectivePlay;
}
