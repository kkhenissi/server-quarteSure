package com.fdc.quartesure.quartesurebackend.service;

import com.fdc.quartesure.quartesurebackend.wrapper.DashboardAnalyticsWrapper;

public interface DashboardAnalyticsService {

    DashboardAnalyticsWrapper getAnalytics(int days);

}