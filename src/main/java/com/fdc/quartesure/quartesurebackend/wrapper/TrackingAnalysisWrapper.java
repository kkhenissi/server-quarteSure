package com.fdc.quartesure.quartesurebackend.wrapper;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.validation.Valid;
import javax.validation.constraints.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TrackingAnalysisWrapper {

    @NotBlank
    @Size(max = 255)
    private String courseKey;

    @NotNull
    private LocalDate raceDate;

    @Size(max = 255)
    private String hippodrome;

    @NotBlank
    @Pattern(regexp = "R[1-9][0-9]*")
    private String reunion;

    @NotBlank
    @Pattern(regexp = "C[1-9][0-9]*")
    private String course;

    @Size(max = 255)
    private String discipline;

    @Positive
    private Integer distance;

    @NotNull
    @Positive
    private Long departMs;

    @NotBlank
    @Pattern(regexp = "T15|T5")
    private String phase;

    @NotNull
    @Positive
    private Long analysedAt;

    @NotBlank
    @Size(max = 255)
    private String configVersion;

    @NotNull
    private JsonNode analysis;

    @Valid
    @NotNull
    @Size(max = 100)
    private List<@NotNull TrackingAlertWrapper> alerts =
            new ArrayList<>();
}