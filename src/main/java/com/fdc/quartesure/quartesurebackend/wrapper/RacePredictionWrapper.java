package com.fdc.quartesure.quartesurebackend.wrapper;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class RacePredictionWrapper {

    private String course;

    private String date;

    private List<Integer> prediction;

    private List<Integer> arrival;

    private Map<Integer, BigDecimal> odds;
}