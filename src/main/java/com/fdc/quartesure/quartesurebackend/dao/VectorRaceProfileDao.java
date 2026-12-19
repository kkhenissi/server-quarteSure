package com.fdc.quartesure.quartesurebackend.dao;

import com.fdc.quartesure.quartesurebackend.POJO.VectorRaceProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface VectorRaceProfileDao extends JpaRepository<VectorRaceProfile, Long> {

    Optional<VectorRaceProfile> findByCourseKeyAndPhaseAndFeatureVersion(
            String courseKey, String phase, String featureVersion);

    /** Corpus d'apprentissage : courses vectorisees dont l'arrivee est connue (toutes sources, tous phases). */
    List<VectorRaceProfile> findByFeatureVersionAndFinishJsonIsNotNullOrderByRaceDateAsc(
            String featureVersion);

    long countByFeatureVersion(String featureVersion);

    long countByFeatureVersionAndSource(String featureVersion, String source);
}
