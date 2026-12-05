package com.fdc.quartesure.quartesurebackend.wrapper;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TrackingAlertEvaluationWrapper {

    private String alertType;

    private boolean evaluated;

    private boolean success;

    private boolean refunded;

    private BigDecimal stake = BigDecimal.ZERO;

    private BigDecimal payout = BigDecimal.ZERO;

    private BigDecimal profit = BigDecimal.ZERO;

}