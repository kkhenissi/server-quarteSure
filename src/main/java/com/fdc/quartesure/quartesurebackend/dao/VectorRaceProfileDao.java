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

    /**
     * Reconstruction F5 : courses F4 historiques avec arrivee, y compris deja enrichies (la ligne F5 est remplacee, jamais
     * dupliquee). Curseur (date, course_key) pour une reprise sans reboucler.
     */
    @Query(value = """
            SELECT p.course_key FROM vector_race_profile p
            WHERE p.feature_version = 'F4' AND p.phase = 'HIST' AND p.finish_json IS NOT NULL
              AND p.race_date BETWEEN :from AND :to
              AND (p.race_date, p.course_key) > (:cursorDate, :cursorKey)
            ORDER BY p.race_date, p.course_key
            LIMIT :limit
            """, nativeQuery = true)
    List<String> findF5RefreshCourseKeys(@Param("from") LocalDate from, @Param("to") LocalDate to,
                                         @Param("cursorDate") LocalDate cursorDate, @Param("cursorKey") String cursorKey,
                                         @Param("limit") int limit);

    /**
     * Reparation F4 : profils HIST dont input_json contient au moins une vitesse >= 1 (echelle x10 erronee). Retourne les
     * identifiants au format du batch (JJMMAAAA-Rx-Cy) ; le curseur (AAAAMMJJ + id) evite tout retraitement en boucle.
     */
    @Query(value = """
            SELECT substring(x.id, 9) FROM (
              SELECT to_char(p.race_date,'YYYYMMDD') || regexp_replace(p.course_key,'^([0-9]{8})-(R[0-9]+)(C[0-9]+)$','\\1-\\2-\\3') AS id
              FROM vector_race_profile p
              WHERE p.feature_version = 'F4' AND p.phase = 'HIST'
                AND p.race_date BETWEEN :from AND :to
                AND EXISTS (SELECT 1 FROM jsonb_array_elements(CAST(p.input_json AS jsonb)->'horses') h
                            WHERE jsonb_typeof(h->'speed') = 'number' AND CAST(h->>'speed' AS numeric) >= 1)
            ) x
            WHERE x.id > :cursor
            ORDER BY x.id
            LIMIT :limit
            """, nativeQuery = true)
    List<String> findF4RepairCourseIds(@Param("from") LocalDate from, @Param("to") LocalDate to,
                                       @Param("cursor") String cursor, @Param("limit") int limit);
}
