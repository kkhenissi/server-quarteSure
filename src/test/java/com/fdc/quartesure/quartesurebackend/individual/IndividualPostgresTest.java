package com.fdc.quartesure.quartesurebackend.individual;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import javax.persistence.Column;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

import static com.fdc.quartesure.quartesurebackend.individual.ChevalPerformanceSyncService.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "safeturf.postgres.local", matches = "true")
@EnabledIfEnvironmentVariable(named = "SAFETURF_TEST_PASSWORD", matches = ".+")
class IndividualPostgresTest {
    private static final String URL = "jdbc:postgresql://127.0.0.1:5433/safeturf_test";
    private final String schema = "individual_" + UUID.randomUUID().toString().replace("-", "");
    private final PerformanceExtractor extractor = new PerformanceExtractor();
    private final ObjectMapper mapper = new ObjectMapper();
    private final LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
    private JdbcTemplate jdbc;
    private ChevalPerformanceSyncService service;
    private ChevalPerformanceSyncRepository states;
    private final Map<String, String> samples = new LinkedHashMap<>();

    @Test
    void persistenceAndTransactions() throws Exception {
        Path sample = PmuRealSamplesTest.sampleFile();
        var ds = new DriverManagerDataSource(URL, "safeturf_test", System.getenv("SAFETURF_TEST_PASSWORD"));
        try (var connection = ds.getConnection(); var stmt = connection.createStatement()) {
            assertEquals(URL, connection.getMetaData().getURL());
            try (var result = stmt.executeQuery("SELECT current_database(), current_user, inet_server_port()")) {
                assertTrue(result.next());
                assertEquals("safeturf_test", result.getString(1));
                assertEquals("safeturf_test", result.getString(2));
                assertEquals(5432, result.getInt(3)); // Docker publishes 5432 as 127.0.0.1:5433
            }
            stmt.execute("CREATE SCHEMA " + schema);
            try {
                ds.setSchema(schema);
                jdbc = new JdbcTemplate(ds);
                assertEquals(schema, jdbc.queryForObject("SELECT current_schema()", String.class));
                jdbc.execute("CREATE TABLE cheval_performance (LIKE public.cheval_performance INCLUDING ALL)");
                jdbc.execute("CREATE TABLE cheval_performance_sync (LIKE public.cheval_performance_sync INCLUDING ALL)");
                jdbc.execute("CREATE TABLE light_perf_string_format (id text PRIMARY KEY, content text)");
                configure(ds);
                loadSamples(sample);
                verifyCorpus();
                verifyChanges(samples.keySet().iterator().next());
                verifyManualBatches();
            } finally {
                try {
                    factory.destroy();
                } finally {
                    stmt.execute("DROP SCHEMA " + schema + " CASCADE");
                }
            }
        }
    }

    private void verifyManualBatches() throws Exception {
        var job = new IndividualCorpusJob(service);
        try {
            assertEquals(new Progress(12, 12, 0, 0, 352, null), service.progress());
            assertTrue(service.withCorpusLock(() -> {
                assertNotNull(service.progress().runningMs());
                assertEquals(IndividualCorpusJob.Start.BUSY, job.start(1).orTimeout(5, TimeUnit.SECONDS).join());
            }));
            jdbc.update("INSERT INTO light_perf_string_format VALUES ('000-bad', 'invalid'), " +
                    "('001-good', ?), ('002-good', ?)", PerformanceExtractorTest.document(""),
                    PerformanceExtractorTest.document(""));
            jdbc.update("UPDATE cheval_performance_sync SET normalization_version='V1' WHERE cheval_id=?",
                    samples.keySet().iterator().next());
            assertEquals(List.of("000-bad", "001-good"), service.nextIds(2));
            var first = runBatch(job, 2);
            assertEquals("COMPLETED_WITH_ERRORS", first.state());
            assertEquals(1, first.failed());
            assertEquals(1, first.updated());
            assertEquals("HORSE_SYNC_FAILED", first.lastError());
            assertEquals(new Progress(15, 12, 3, 1, 352, null), service.progress());
            assertEquals("002-good", service.nextIds(1).get(0));
            assertEquals(2, runBatch(job, 2).updated());
            assertEquals(1, runBatch(job, 500).failed());
            source("000-bad", PerformanceExtractorTest.document(""));
            assertEquals(1, runBatch(job, 1).updated());
            assertEquals(new Progress(15, 15, 0, 0, 352, null), service.progress());
            assertTrue(service.nextIds(500).isEmpty());
        } finally {
            job.stop();
        }
    }

    private IndividualCorpusJob.Run runBatch(IndividualCorpusJob job, int limit) throws Exception {
        assertEquals(IndividualCorpusJob.Start.ACCEPTED, job.start(limit).get(5, TimeUnit.SECONDS));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            var run = job.status().batch();
            if (!run.state().startsWith("RUNNING")) return run;
            Thread.sleep(25);
        }
        throw new AssertionError("Batch did not finish");
    }

    private void configure(DriverManagerDataSource ds) {
        factory.setDataSource(ds);
        factory.setPackagesToScan(getClass().getPackageName());
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "none",
                "hibernate.physical_naming_strategy", "org.springframework.boot.orm.jpa.hibernate.SpringPhysicalNamingStrategy",
                "hibernate.show_sql", "false"));
        factory.afterPropertiesSet();
        var emf = Objects.requireNonNull(factory.getObject());
        var em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        states = new JpaRepositoryFactory(em).getRepository(ChevalPerformanceSyncRepository.class);
        var rows = new ChevalPerformanceRepository(new NamedParameterJdbcTemplate(jdbc));
        service = new ChevalPerformanceSyncService(jdbc, rows, states, extractor, new JpaTransactionManager(emf));
    }

    private void loadSamples(Path sample) throws IOException {
        try (var reader = Files.newBufferedReader(sample, StandardCharsets.UTF_8)) {
            String separator = reader.readLine().contains("\t") ? "\t" : ",";
            String line;
            while ((line = reader.readLine()) != null) {
                String[] pair = line.split(separator, 2);
                String id = unquote(pair[0]), json = unquote(pair[1]);
                samples.put(id, json);
                jdbc.update("INSERT INTO light_perf_string_format VALUES (?, ?)", id, json);
            }
        }
        assertEquals(12, samples.size());
    }

    private static String unquote(String value) {
        return value.startsWith("\"") ? value.substring(1, value.length() - 1).replace("\"\"", "\"") : value;
    }

    private void verifyCorpus() throws Exception {
        assertEquals(new Report(12, 0, 0), service.syncCorpus(4), () ->
                jdbc.queryForList("SELECT last_error FROM cheval_performance_sync").toString());
        assertEquals(12, states.count());
        assertEquals(352, countRows());
        var fields = Arrays.stream(ChevalPerformance.class.getDeclaredFields())
                .filter(f -> f.isAnnotationPresent(Column.class)).toList();
        assertEquals(56, fields.size());
        for (var entry : samples.entrySet()) {
            String id = entry.getKey();
            success(id, entry.getValue());
            var expected = new HashMap<String, ChevalPerformance>();
            for (var p : extractor.extract(id, entry.getValue())) expected.put(p.getCourseId(), p);
            for (var row : jdbc.queryForList("SELECT * FROM cheval_performance WHERE cheval_id=?", id)) {
                assertEquals(56, row.size());
                var p = expected.remove(row.get("course_id"));
                assertNotNull(p);
                for (var field : fields) {
                    field.setAccessible(true);
                    String column = field.getAnnotation(Column.class).name();
                    assertTrue(row.containsKey(column), column);
                    Object wanted = field.get(p), actual = row.get(column);
                    if (wanted instanceof BigDecimal n) {
                        assertEquals(0, n.compareTo(assertInstanceOf(BigDecimal.class, actual)), column);
                    } else if (wanted instanceof LocalDate date) {
                        assertEquals(date, ((java.sql.Date) actual).toLocalDate(), column);
                    } else assertEquals(wanted, actual, column);
                }
            }
            assertTrue(expected.isEmpty());
        }
        assertEquals(4, jdbc.queryForObject("SELECT count(*) FROM cheval_performance WHERE sg_last_reference_odd=0", Integer.class));
        assertEquals(78, jdbc.queryForObject("SELECT count(*) FROM cheval_performance WHERE runner_calculated_weight IS NULL", Integer.class));
        var before = versions();
        assertEquals(new Report(0, 12, 0), service.syncCorpus(5));
        assertEquals(before, versions());
        assertEquals(352, countRows());
    }

    private int countRows() {
        return jdbc.queryForObject("SELECT count(*) FROM cheval_performance", Integer.class);
    }

    private List<Map<String,Object>> versions() {
        return jdbc.queryForList("""
                SELECT cheval_id, course_id, xmin::text AS version FROM cheval_performance
                UNION ALL SELECT cheval_id, NULL, xmin::text FROM cheval_performance_sync ORDER BY 1, 2
                """);
    }

    private ChevalPerformanceSync success(String id, String json) {
        var state = states.findById(id).orElseThrow();
        assertEquals(fingerprint(json), state.getContentHash());
        assertEquals("V2", state.getNormalizationVersion());
        assertNull(state.getLastError());
        assertNotNull(state.getLastSuccess());
        assertEquals(state.getLastSuccess(), state.getLastAttempt());
        return state;
    }

    private void verifyChanges(String id) throws Exception {
        var root = (ObjectNode) mapper.readTree(samples.get(id));
        var runner = (ObjectNode) root.path("runner");
        var race = (ObjectNode) runner.path("racesRun").get(0);
        runner.putArray("racesRun").add(race);
        String course = extractor.extract(id, root.toString()).get(0).getCourseId();
        String otherRows = "SELECT * FROM cheval_performance WHERE cheval_id=? AND course_id<>? ORDER BY course_id";
        var old = jdbc.queryForList(otherRows, id, course);
        assertFalse(old.isEmpty());
        String name = "UPSERT_TEST";
        race.put("raceName", name);
        String changed = root.toString();
        source(id, changed);
        assertEquals(Outcome.UPDATED, service.syncHorse(id));
        success(id, changed);
        assertEquals(name, raceName(id, course));
        assertEquals(old, jdbc.queryForList(otherRows, id, course));
        assertEquals(352, countRows());

        jdbc.update("UPDATE cheval_performance_sync SET normalization_version='V1' WHERE cheval_id=?", id);
        jdbc.update("UPDATE cheval_performance SET race_name='STALE' WHERE cheval_id=? AND course_id=?", id, course);
        assertEquals(Outcome.UPDATED, service.syncHorse(id));
        assertEquals(name, raceName(id, course));
        var previous = success(id, changed);

        // Reject the success record after the JDBC upsert, not during extraction.
        race.put("raceName", "ROLLBACK_TEST");
        String failing = root.toString();
        source(id, failing);
        jdbc.execute("ALTER TABLE cheval_performance_sync ADD CONSTRAINT reject_hash CHECK (content_hash <> '"
                + fingerprint(failing) + "')");
        assertEquals(Outcome.FAILED, service.syncHorse(id));
        assertEquals(name, raceName(id, course));
        var failed = states.findById(id).orElseThrow();
        assertEquals(previous.getContentHash(), failed.getContentHash());
        assertEquals(previous.getLastSuccess(), failed.getLastSuccess());
        assertEquals("V2", failed.getNormalizationVersion());
        assertNotNull(failed.getLastError());
        assertTrue(failed.getLastAttempt().isAfter(previous.getLastAttempt()));
        jdbc.execute("ALTER TABLE cheval_performance_sync DROP CONSTRAINT reject_hash");

        var pool = Executors.newFixedThreadPool(2);
        try {
            var barrier = new CyclicBarrier(2);
            Callable<Outcome> task = () -> {
                barrier.await(10, TimeUnit.SECONDS);
                return service.syncHorse(id);
            };
            var first = pool.submit(task);
            var second = pool.submit(task);
            var outcomes = List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
            assertEquals(Set.of(Outcome.UPDATED, Outcome.UNCHANGED), new HashSet<>(outcomes));
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));
        }
        success(id, failing);
        assertEquals("ROLLBACK_TEST", raceName(id, course));
        assertEquals(old, jdbc.queryForList(otherRows, id, course));
        assertEquals(352, countRows());
        assertEquals(12, states.count());
    }

    private void source(String id, String json) {
        assertEquals(1, jdbc.update("UPDATE light_perf_string_format SET content=? WHERE id=?", json, id));
    }

    private String raceName(String id, String course) {
        return jdbc.queryForObject("SELECT race_name FROM cheval_performance WHERE cheval_id=? AND course_id=?",
                String.class, id, course);
    }
}
