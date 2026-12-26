package com.fdc.quartesure.quartesurebackend.dao;

import com.fdc.quartesure.quartesurebackend.POJO.VectorRaceProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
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
    // ---- F5 (ajouts ; aucune requete F4 modifiee)

    /** Candidates F5 : meme version, effectif, discipline, strictement anterieures, arrivee connue. */
    List<VectorRaceProfile> findByFeatureVersionAndNbPartantsAndDisciplineAndRaceDateLessThanAndFinishJsonIsNotNull(
            String featureVersion, Integer nbPartants, String discipline, LocalDate before);

    long countByFeatureVersionAndInputJsonContaining(String featureVersion, String fragment);

    /** Courses F4 avec arrivee sans ligne F5, triees par date : enrichissement progressif et idempotent. */
    @Query(value = """
            SELECT p.course_key FROM vector_race_profile p
            WHERE p.feature_version = 'F4' AND p.finish_json IS NOT NULL
              AND p.race_date BETWEEN :from AND :to
              AND NOT EXISTS (SELECT 1 FROM vector_race_profile f
                              WHERE f.course_key = p.course_key AND f.feature_version = 'F5')
            GROUP BY p.course_key
            ORDER BY min(p.race_date), p.course_key
            LIMIT :limit
            """, nativeQuery = true)
    List<String> findPendingF5CourseKeys(@Param("from") LocalDate from, @Param("to") LocalDate to, @Param("limit") int limit);
}
