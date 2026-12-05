package com.fdc.quartesure.quartesurebackend.wrapper;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.validation.constraints.*;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TrackingAlertWrapper {

    @NotBlank
    @Pattern(regexp = "CANDIDATE|SURPRISE|OPEN|DUTCHING")
    private String alertType;

    @Positive
    private Integer horseNumber;

    @NotNull
    @Min(0)
    @Max(15)
    private Integer minutesBeforeStart;

    @NotNull
    @Positive
    private Long alertAt;

    @NotNull
    private JsonNode alert;
}