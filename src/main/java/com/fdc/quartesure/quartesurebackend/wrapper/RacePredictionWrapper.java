package com.fdc.quartesure.quartesurebackend.wrapper;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class RacePredictionWrapper {

    private String course;
    private String date;
    private List<Integer> prediction;
    private List<Integer> arrival;

}