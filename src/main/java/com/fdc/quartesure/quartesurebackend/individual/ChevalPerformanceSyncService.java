package com.fdc.quartesure.quartesurebackend.individual;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

@Service
public class ChevalPerformanceSyncService {
    private static final String NORMALIZATION_VERSION = "V2";
    private final JdbcTemplate jdbc;
    private final ChevalPerformanceRepository performances;
    private final ChevalPerformanceSyncRepository states;
    private final PerformanceExtractor extractor;
    private final TransactionTemplate tx;

    public ChevalPerformanceSyncService(JdbcTemplate jdbc, ChevalPerformanceRepository performances,
            ChevalPerformanceSyncRepository states, PerformanceExtractor extractor,
            PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.performances = performances;
        this.states = states;
        this.extractor = extractor;
        this.tx = new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public enum Outcome { UPDATED, UNCHANGED, FAILED }

    public record Report(int updated, int unchanged, int failed) {}

    public Report syncCorpus(int pageSize) {
        if (pageSize <= 0) throw new IllegalArgumentException("Invalid page size");
        int updated = 0, unchanged = 0, failed = 0;
        String cursor = null;
        while (true) {
            var ids = cursor == null
                    ? jdbc.queryForList("SELECT id FROM light_perf_string_format ORDER BY id LIMIT ?", String.class, pageSize)
                    : jdbc.queryForList("SELECT id FROM light_perf_string_format WHERE id > ? ORDER BY id LIMIT ?",
                            String.class, cursor, pageSize);
            if (ids.isEmpty()) return new Report(updated, unchanged, failed);
            for (String id : ids) {
                switch (syncHorse(id)) {
                    case UPDATED -> updated++;
                    case UNCHANGED -> unchanged++;
                    case FAILED -> failed++;
                }
                cursor = id;
            }
        }
    }

    // Two-key namespace is disjoint from the single-key locks in syncHorse.
    private static final int CORPUS_LOCK = 731904;
    private static final String SUCCESS = """
            (s.normalization_version = ? AND s.last_success IS NOT NULL
             AND s.content_hash IS NOT NULL AND s.last_error IS NULL)
            """;
    private static final String SOURCES = """
            FROM light_perf_string_format h
            LEFT JOIN cheval_performance_sync s ON s.cheval_id = h.id
            """;

    public record Progress(long total, long synchronizedV2, long remaining, long errors,
                           long performances, Long runningMs) {}

    public Progress progress() {
        String sql = """
                SELECT count(*), count(*) FILTER (WHERE %s),
                       count(*) FILTER (WHERE s.last_error IS NOT NULL),
                       (SELECT count(*) FROM cheval_performance),
                       (SELECT COALESCE((extract(epoch FROM clock_timestamp() - a.xact_start)*1000)::bigint, 0)
                          FROM pg_locks l JOIN pg_stat_activity a USING (pid)
                         WHERE l.locktype='advisory' AND l.granted AND l.classid=? AND l.objid=1
                           AND l.objsubid=2 AND a.datname=current_database() LIMIT 1)
                %s
                """.formatted(SUCCESS, SOURCES);
        return jdbc.queryForObject(sql, (rs, i) -> new Progress(rs.getLong(1), rs.getLong(2),
                rs.getLong(1) - rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getObject(5, Long.class)),
                NORMALIZATION_VERSION, CORPUS_LOCK);
    }

    // Only the coordination lock spans the batch. syncHorse suspends this transaction.
    boolean withCorpusLock(Runnable work) {
        return Boolean.TRUE.equals(tx.execute(status -> {
            if (!Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT pg_try_advisory_xact_lock(?, 1)", Boolean.class, CORPUS_LOCK))) return false;
            work.run();
            return true;
        }));
    }

    List<String> nextIds(int limit) {
        // Materialize a single bounded page of keys before updating its selection criteria.
        return jdbc.queryForList("SELECT h.id " + SOURCES + " WHERE " + SUCCESS + """
                IS NOT TRUE
                ORDER BY (s.last_error IS NOT NULL), s.last_attempt NULLS FIRST, h.id LIMIT ?
                """, String.class, NORMALIZATION_VERSION, limit);
    }

    public Outcome syncHorse(String id) {
        try {
            return tx.execute(status -> {
                // Serialize concurrent imports of this horse before reading its snapshot.
                jdbc.queryForList("SELECT pg_advisory_xact_lock(hashtext(?))", id);
                String json = jdbc.queryForObject("SELECT content FROM light_perf_string_format WHERE id = ?",
                        String.class, id);
                if (json == null) throw new IllegalArgumentException("Missing content");
                String hash = fingerprint(json);
                if (states.findById(id).filter(s -> hash.equals(s.getContentHash())
                        && NORMALIZATION_VERSION.equals(s.getNormalizationVersion()) && s.getLastError() == null)
                        .isPresent()) return Outcome.UNCHANGED;
                performances.upsert(extractor.extract(id, json));
                states.success(id, hash, NORMALIZATION_VERSION);
                return Outcome.UPDATED;
            });
        } catch (RuntimeException error) {
            String reason = error.getClass().getSimpleName();
            if (error instanceof IllegalArgumentException) reason += ": " + error.getMessage();
            String message = reason;
            tx.executeWithoutResult(status -> states.failure(id, message));
            return Outcome.FAILED;
        }
    }

    static String fingerprint(String json) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(json.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
