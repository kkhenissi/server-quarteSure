package com.fdc.quartesure.quartesurebackend.dao;

import com.fdc.quartesure.quartesurebackend.POJO.CurrentCourseStringFormat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;


public interface CurrentCourseStringFormatDao extends JpaRepository<CurrentCourseStringFormat, String> {
    Optional<CurrentCourseStringFormat> findById(@Param("id") String id);

    /**
     * Courses stockees (id DDMMYYYY-Rx-Cy) avec au moins 12 partants, pas encore vectorisees (cle moteur
     * DDMMYYYY-RxCy), triees par date puis id. Le curseur "AAAAMMJJ|id" permet de paginer sans reboucler sur
     * les courses rejetees (elles ne sont jamais enregistrees).
     */
    @Query(value = """
            SELECT t.id FROM current_course_string_format t
            WHERE to_date(left(t.id,8),'DDMMYYYY') BETWEEN to_date(:from,'YYYYMMDD') AND to_date(:to,'YYYYMMDD')
              AND (to_char(to_date(left(t.id,8),'DDMMYYYY'),'YYYYMMDD') || t.id) > :cursor
              AND (SELECT count(*) FROM jsonb_array_elements(CAST(t.content AS jsonb)->'participants') p
                   WHERE p->>'statut' = 'PARTANT') >= :minPartants
              AND NOT EXISTS (SELECT 1 FROM vector_race_profile v
                              WHERE v.course_key = replace(t.id,'-C','C') AND v.feature_version = :version)
            ORDER BY to_char(to_date(left(t.id,8),'DDMMYYYY'),'YYYYMMDD') || t.id
            LIMIT :limit
            """, nativeQuery = true)
    List<String> findPendingVectorCourseIds(@Param("from") String from, @Param("to") String to,
                                            @Param("cursor") String cursor, @Param("version") String version, @Param("minPartants") int minPartants,
                                            @Param("limit") int limit);

    /**
     * Reconstruction : memes courses que ci-dessus, y compris celles deja vectorisees (le profil existant est remplace par
     * l'upsert de l'ingestion, jamais duplique). Le curseur garantit la reprise sans reboucler.
     */
    @Query(value = """
            SELECT t.id FROM current_course_string_format t
            WHERE to_date(left(t.id,8),'DDMMYYYY') BETWEEN to_date(:from,'YYYYMMDD') AND to_date(:to,'YYYYMMDD')
              AND (to_char(to_date(left(t.id,8),'DDMMYYYY'),'YYYYMMDD') || t.id) > :cursor
              AND (SELECT count(*) FROM jsonb_array_elements(CAST(t.content AS jsonb)->'participants') p
                   WHERE p->>'statut' = 'PARTANT') >= :minPartants
            ORDER BY to_char(to_date(left(t.id,8),'DDMMYYYY'),'YYYYMMDD') || t.id
            LIMIT :limit
            """, nativeQuery = true)
    List<String> findVectorCourseIdsForRebuild(@Param("from") String from, @Param("to") String to,
                                               @Param("cursor") String cursor, @Param("minPartants") int minPartants,
                                               @Param("limit") int limit);
}
