package com.fdc.quartesure.quartesurebackend.wrapper;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TrackingPersistenceResponseWrapper {

    private Long analysisId;

    private String courseKey;

    private String phase;

    private String configVersion;

    private boolean created;

    private int alertsSaved;

    private String message;
}