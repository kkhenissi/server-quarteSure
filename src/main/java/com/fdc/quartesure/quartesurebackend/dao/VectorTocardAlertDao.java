package com.fdc.quartesure.quartesurebackend.dao;

import com.fdc.quartesure.quartesurebackend.POJO.VectorTocardAlert;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface VectorTocardAlertDao extends JpaRepository<VectorTocardAlert, Long> {

    Optional<VectorTocardAlert> findByAlertKey(String alertKey);

    List<VectorTocardAlert> findByRaceDateBetween(LocalDate from, LocalDate to);
}
