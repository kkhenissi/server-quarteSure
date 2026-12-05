package com.fdc.quartesure.quartesurebackend.service;

import com.fdc.quartesure.quartesurebackend.wrapper.TrackingAnalysisWrapper;
import com.fdc.quartesure.quartesurebackend.wrapper.TrackingPersistenceResponseWrapper;

public interface TrackingService {

    TrackingPersistenceResponseWrapper saveAnalysis(
            TrackingAnalysisWrapper request
    );
}