package com.fdc.quartesure.quartesurebackend.individual;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChevalPerformanceSyncRepository extends JpaRepository<ChevalPerformanceSync, String> {
    @Modifying
    @Query(value = """
            INSERT INTO cheval_performance_sync (cheval_id, content_hash, normalization_version, last_success, last_attempt)
            VALUES (:id, :hash, :version, now(), now())
            ON CONFLICT (cheval_id) DO UPDATE SET content_hash = excluded.content_hash,
                normalization_version = excluded.normalization_version,
                last_success = now(), last_attempt = now(), last_error = NULL
            """, nativeQuery = true)
    void success(@Param("id") String id, @Param("hash") String hash, @Param("version") String version);

    @Modifying
    @Query(value = """
            INSERT INTO cheval_performance_sync (cheval_id, last_error, last_attempt)
            VALUES (:id, :error, now())
            ON CONFLICT (cheval_id) DO UPDATE SET last_error = excluded.last_error, last_attempt = now()
            """, nativeQuery = true)
    void failure(@Param("id") String id, @Param("error") String error);
}
