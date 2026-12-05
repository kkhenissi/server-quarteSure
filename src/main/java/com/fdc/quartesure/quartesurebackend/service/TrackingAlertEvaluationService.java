package com.fdc.quartesure.quartesurebackend.service;

import com.fdc.quartesure.quartesurebackend.POJO.TrackingAlert;
import com.fdc.quartesure.quartesurebackend.POJO.TrackingRaceResult;
import com.fdc.quartesure.quartesurebackend.wrapper.TrackingAlertEvaluationWrapper;

public interface TrackingAlertEvaluationService {

    TrackingAlertEvaluationWrapper evaluate(
            TrackingAlert alert,
            TrackingRaceResult result
    );

}