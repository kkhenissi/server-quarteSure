package com.fdc.quartesure.quartesurebackend.individual;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.*;

import static com.fdc.quartesure.quartesurebackend.individual.IndividualPalmaresService.*;
import static com.fdc.quartesure.quartesurebackend.individual.IndividualPalmaresService.Configuration.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "safeturf.postgres.local", matches = "true")
@EnabledIfEnvironmentVariable(named = "SAFETURF_TEST_PASSWORD", matches = ".+")
class IndividualPalmaresPostgresTest {
    private static final String URL = "jdbc:postgresql://127.0.0.1:5433/safeturf_test";
    private static final LocalDate DATE = LocalDate.of(2025, 6, 15);
    private static final Partant A = new Partant(7, "001", new BigDecimal("60"), 4, 0);
    private final String schema = "individual_palmares_" + UUID.randomUUID().toString().replace("-", "");
    private Connection connection;
    private JdbcTemplate jdbc;
    private IndividualPalmaresService service;
    private int sequence;
    private int reads;

    @BeforeEach
    void isolate() throws Exception {
        var ds = new DriverManagerDataSource(URL, "safeturf_test", System.getenv("SAFETURF_TEST_PASSWORD"));
        connection = ds.getConnection();
        connection.setAutoCommit(false);
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
        assertEquals(URL, connection.getMetaData().getURL());
        assertEquals("safeturf_test", jdbc.queryForObject("SELECT current_database()", String.class));
        assertEquals("safeturf_test", jdbc.queryForObject("SELECT current_user", String.class));
        assertEquals(5432, jdbc.queryForObject("SELECT inet_server_port()", Integer.class));
        jdbc.execute("CREATE SCHEMA " + schema);
        jdbc.execute("SET LOCAL search_path TO " + schema);
        assertEquals(schema, jdbc.queryForObject("SELECT current_schema()", String.class));
        jdbc.execute("CREATE TABLE cheval_performance (LIKE public.cheval_performance INCLUDING ALL)");

        // Count JDBC connection requests on the service path only.
        var history = new SingleConnectionDataSource(connection, true) {
            @Override
            public Connection getConnection() throws java.sql.SQLException {
                reads++;
                return super.getConnection();
            }
        };
        service = new IndividualPalmaresService(new NamedParameterJdbcTemplate(history));
    }

    @AfterEach
    void rollback() throws Exception {
        if (connection == null) return;
        try (var db = connection) {
            db.rollback();
            assertEquals(0, jdbc.queryForObject(
                    "SELECT count(*) FROM pg_namespace WHERE nspname = ?", Integer.class, schema));
        }
    }

    private Course course(String discipline) {
        return new Course(DATE, discipline, 2000, "V", "Bon", "VOLTE");
    }

    private void insert(String id, String discipline, LocalDate date, String status, Integer rank,
                        Integer distance, String kg, Integer rail, Integer setback, String mode, String track) {
        jdbc.update("""
                INSERT INTO cheval_performance (cheval_id, course_id, race_number, racecourse_code,
                    race_date, discipline, arrival_status, runner_rank, runners_count, distance,
                    runner_calculated_weight, rail_position, setback_meters, starting_mode, track_normalized)
                VALUES (?, ?, 1, 'V', ?, ?, ?, ?, 12, ?, ?, ?, ?, ?, ?)
                """, id, "race-" + ++sequence, date, discipline, status, rank, distance,
                kg == null ? null : new BigDecimal(kg), rail, setback, mode, track);
    }

    private void flat(String id, LocalDate date, String status, Integer rank) {
        insert(id, "PLAT", date, status, rank, 2000, "60", 4, null, null, "BON");
    }

    private Bilan get(Palmares p, Configuration c) {
        return p.bilans().stream().filter(b -> b.configuration() == c).findFirst().orElseThrow();
    }

    @Test
    void groupedResultsAndDates() {
        var yesterday = DATE.minusDays(1);
        flat("001", LocalDate.of(2024, 6, 14), "PLACE", 1);
        flat("001", LocalDate.of(2024, 6, 15), "PLACE", 3);
        flat("001", yesterday, "PLACE", 4);
        flat("001", yesterday, "PLACE", 5);
        flat("001", yesterday, "DISQUALIFIE_POUR_ALLURE_IRREGULIERE", null);
        flat("001", yesterday, "TOMBE", null);
        flat("001", yesterday, "PLACE", null);
        flat("001", yesterday, "PLACE", 0);
        flat("001", yesterday, "NON_PARTANT", 1);
        flat("001", yesterday, "NP", null);
        flat("001", DATE, "PLACE", 1);
        flat("001", DATE.plusDays(1), "PLACE", 1);
        insert("001", "HAIE", yesterday, "PLACE", 1, 2000, "60", null, null, null, "BON");
        flat("1", yesterday, "PLACE", 2);
        var b = new Partant(1, "1", null, null, null);
        var empty = new Partant(8, "absent", new BigDecimal("60"), 4, null);
        var runners = List.of(A, b, empty);
        var result = service.calculer(course("PLAT"), runners);
        assertEquals(1, reads);
        assertEquals(runners, result.stream().map(Palmares::partant).toList());

        // Eight starts, six known outcomes, four ranked. Only the win predates the window.
        var all = new Indicateurs(8, 4, 1, 2, 3, 4, 1, 1, 2, 75., 400./6, 75., 50., 400./6, 12.5);
        var recent = new Indicateurs(7, 3, 0, 1, 2, 3, 1, 1, 2, 500./7, 60., 200./3, 40., 60., 100./7);
        for (var entry : result.get(0).bilans()) {
            assertEquals(all, entry.historique());
            assertEquals(recent, entry.douzeMois());
        }
        var second = new Indicateurs(1, 1, 0, 1, 1, 1, 0, 0, 0, 100., 100., 100., 100., 100., 0.);
        assertEquals(new Bilan(GLOBAL, second, second), get(result.get(1), GLOBAL));
        assertEquals(new Bilan(POIDS, null, null), get(result.get(1), POIDS));
        assertEquals(new Bilan(DISTANCE_CORDE, null, null), get(result.get(1), DISTANCE_CORDE));
        var none = new Indicateurs(0, 0, 0, 0, 0, 0, 0, 0, 0, null, null, null, null, null, null);
        for (var entry : result.get(2).bilans())
            assertEquals(new Bilan(entry.configuration(), none, none), entry);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ATTELE", "MONTE", "PLAT", "HAIE", "STEEPLECHASE", "CROSS"})
    void configurationsAndBoundaries(String discipline) {
        var day = DATE.minusDays(1);
        insert("001", discipline, day, "PLACE", 1, 1800, "62", 4, 0, "VOLTE", "BON");
        insert("001", discipline, day, "PLACE", 2, 2200, "58", 5, 25, "VOLTE", "LOURD");
        insert("001", discipline, day, "PLACE", 3, 1799, "60", 4, 0, "VOLTE", "BON");
        insert("001", discipline, day, "PLACE", 4, 2201, "60", 4, 0, "VOLTE", "BON");
        insert("001", discipline, day, "PLACE", 5, 2000, "57.99", 3, 0, "AUTOSTART", "BON");
        insert("001", discipline, day, "PLACE", 6, 2000, "62.01", 4, null, "UNKNOWN", null);
        insert("001", discipline, day, "PLACE", 7, null, null, null, null, null, null);
        jdbc.update("UPDATE cheval_performance SET racecourse_code = 'X' WHERE runner_rank IN (2, 7)");
        var p = service.calculer(course(discipline), List.of(A)).get(0);
        var expected = new EnumMap<Configuration, Integer>(Configuration.class);
        expected.putAll(Map.of(GLOBAL, 7, DISTANCE, 4, HIPPODROME, 5, HIPPODROME_DISTANCE, 3));
        switch (discipline) {
            case "ATTELE" -> expected.putAll(Map.of(RECUL, 4, DISTANCE_RECUL, 2,
                    DISTANCE_RECUL_MODE_DEPART, 1, HIPPODROME_DISTANCE_MODE_DEPART, 1));
            case "MONTE" -> expected.putAll(Map.of(POIDS, 4, DISTANCE_POIDS, 2,
                    DISTANCE_RECUL, 2, HIPPODROME_DISTANCE_POIDS, 1));
            default -> {
                expected.putAll(Map.of(POIDS, 4, TERRAIN, 4, DISTANCE_POIDS, 2,
                        DISTANCE_TERRAIN, 2, HIPPODROME_DISTANCE_TERRAIN, 2));
                if ("PLAT".equals(discipline)) expected.putAll(Map.of(CORDE, 4, DISTANCE_CORDE, 2));
            }
        }
        assertEquals(expected.size(), p.bilans().size());
        expected.forEach((config, count) -> {
            var entry = get(p, config);
            assertEquals(count, entry.historique().disputees(), config.name());
            assertEquals(entry.historique(), entry.douzeMois());
        });
    }

    @Test
    void missingContextAndUnknownResults() {
        insert("001", "ATTELE", DATE.minusDays(1), "PLACE", null, null, null, null, null, null, null);
        var target = new Course(DATE, "ATTELE", null, null, null, "UNKNOWN");
        var p = service.calculer(target, List.of(A)).get(0);
        var unknown = new Indicateurs(1, 0, 0, 0, 0, 0, 0, 0, 1, 0., null, null, null, null, 0.);
        assertEquals(new Bilan(GLOBAL, unknown, unknown), get(p, GLOBAL));
        assertEquals(0, get(p, RECUL).historique().disputees());
        for (var entry : p.bilans()) {
            if (entry.configuration() != GLOBAL && entry.configuration() != RECUL)
                assertEquals(new Bilan(entry.configuration(), null, null), entry);
        }
    }
}
