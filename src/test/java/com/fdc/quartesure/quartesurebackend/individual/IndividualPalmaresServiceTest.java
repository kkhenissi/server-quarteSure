package com.fdc.quartesure.quartesurebackend.individual;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.*;

import static com.fdc.quartesure.quartesurebackend.individual.IndividualPalmaresService.*;
import static com.fdc.quartesure.quartesurebackend.individual.IndividualPalmaresService.Configuration.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class IndividualPalmaresServiceTest {
    private static final LocalDate DATE = LocalDate.of(2024, 2, 29);
    private static final Partant A = new Partant(3, "001", new BigDecimal("60"), 4, 0);
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final IndividualPalmaresService service = new IndividualPalmaresService(jdbc);

    private Course course(String discipline) {
        return new Course(DATE, discipline, 2000, "V", "Bon", "VOLTE");
    }

    private ResultSet row(String status, Integer rank) throws Exception {
        var rs = mock(ResultSet.class);
        when(rs.getString("cheval_id")).thenReturn("001");
        when(rs.getObject("race_date", LocalDate.class)).thenReturn(DATE.minusMonths(12));
        when(rs.getString("arrival_status")).thenReturn(status);
        when(rs.getObject("runner_rank", Integer.class)).thenReturn(rank);
        return rs;
    }

    private void rows(ResultSet... data) {
        doAnswer(call -> {
            RowCallbackHandler handler = call.getArgument(2);
            for (var rs : data) handler.processRow(rs);
            return null;
        }).when(jdbc).query(anyString(), anyMap(), any(RowCallbackHandler.class));
    }

    private Bilan bilan(Palmares p, Configuration c) {
        return p.bilans().stream().filter(b -> b.configuration() == c).findFirst().orElseThrow();
    }

    @Test
    void singleStrictQueryAndCalendarBoundary() throws Exception {
        var old = row("PLACE", 1);
        when(old.getObject("race_date", LocalDate.class)).thenReturn(LocalDate.of(2023, 2, 27));
        rows(old, row("PLACE", 5));
        var b = new Partant(7, "1", null, null, null);
        var results = service.calculer(course("PLAT"), List.of(A, b));
        verify(jdbc).query(argThat((String sql) -> sql.contains("race_date < :date")
                        && sql.contains("cheval_id IN (:ids)") && sql.contains("discipline = :discipline")),
                eq(Map.of("ids", Set.of("001", "1"), "date", DATE, "discipline", "PLAT")),
                any(RowCallbackHandler.class));
        verifyNoMoreInteractions(jdbc);
        var global = bilan(results.get(0), GLOBAL);
        assertEquals(2, global.historique().disputees());
        assertEquals(1, global.douzeMois().disputees());
        assertEquals(0, global.douzeMois().victoires());
        assertEquals(b, results.get(1).partant());
        assertEquals(new Indicateurs(0,0,0,0,0,0,0,0,0,null,null,null,null,null,null),
                bilan(results.get(1), GLOBAL).historique());
    }

    @Test
    void countsAndPercentages() throws Exception {
        rows(row("PLACE", 1), row("PLACE", 3), row("PLACE", 4), row("PLACE", 5),
                row("DISQUALIFIE_POUR_ALLURE_IRREGULIERE", 1), row("ARRETE", null),
                row("TOMBE_JOCKEY", null), row("PLACE", null), row("PLACE", 0), row("NP", 1),
                row("NON_PARTANT", null), row(null, null));
        var i = bilan(service.calculer(course("MONTE"), List.of(A)).get(0), GLOBAL).historique();
        assertEquals(new Indicateurs(10,4,1,2,3,4,1,2,3,70.,400./7,75.,300./7,400./7,10.), i);
        assertEquals(i.fiabilite() * i.competitivite() / 100, i.regulariteTop4(), 1e-10);
    }

    @Test
    void unknownOnly() throws Exception {
        rows(row("PLACE", -1));
        var i = bilan(service.calculer(course("PLAT"), List.of(A)).get(0), GLOBAL).historique();
        assertEquals(0., i.couverture());
        assertNull(i.fiabilite());
        assertNull(i.competitivite());
        assertNull(i.regulariteTop4());
        assertNull(i.regulariteTop5());
        assertEquals(0., i.tauxDai());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PLAT","HAIE","CROSS","STEEPLECHASE","MONTE","ATTELE"})
    void configurations(String discipline) {
        var expected = EnumSet.of(GLOBAL, DISTANCE, HIPPODROME, HIPPODROME_DISTANCE);
        switch (discipline) {
            case "ATTELE" -> expected.addAll(List.of(RECUL, DISTANCE_RECUL, DISTANCE_RECUL_MODE_DEPART,
                    HIPPODROME_DISTANCE_MODE_DEPART));
            case "MONTE" -> expected.addAll(List.of(POIDS, DISTANCE_POIDS, HIPPODROME_DISTANCE_POIDS, DISTANCE_RECUL));
            default -> {
                expected.addAll(List.of(POIDS, TERRAIN, DISTANCE_POIDS, DISTANCE_TERRAIN, HIPPODROME_DISTANCE_TERRAIN));
                if (discipline.equals("PLAT")) expected.addAll(List.of(CORDE, DISTANCE_CORDE));
            }
        }
        var result = service.calculer(course(discipline), List.of(A)).get(0);
        assertEquals(expected, new HashSet<>(result.bilans().stream().map(Bilan::configuration).toList()));
    }

    @Test
    void missingIsDistinctFromZero() throws Exception {
        var zero = row("PLACE", 2);
        when(zero.getObject("setback_meters", Integer.class)).thenReturn(0);
        rows(zero, row("PLACE", 3));
        var c = new Course(DATE, "ATTELE", null, null, null, "UNKNOWN");
        var p = service.calculer(c, List.of(A)).get(0);
        assertEquals(2, bilan(p, GLOBAL).historique().disputees());
        assertEquals(1, bilan(p, RECUL).historique().disputees());
        assertNull(bilan(p, DISTANCE_RECUL).historique());
        assertNull(bilan(p, HIPPODROME).douzeMois());
        var missing = new Partant(3, "001", null, null, null);
        assertNull(bilan(service.calculer(course("MONTE"), List.of(missing)).get(0), DISTANCE_RECUL).historique());
    }

    @Test
    void inclusiveTolerancesAndExactRail() throws Exception {
        var data = new ArrayList<ResultSet>();
        for (int delta : new int[]{-201, -200, 200, 201}) {
            var rs = row("PLACE", 1);
            when(rs.getObject("distance", Integer.class)).thenReturn(2000 + delta);
            when(rs.getBigDecimal("runner_calculated_weight")).thenReturn(BigDecimal.valueOf(6000 + delta, 2));
            when(rs.getObject("rail_position", Integer.class)).thenReturn(delta > 0 ? 4 : 5);
            when(rs.getString("racecourse_code")).thenReturn("V");
            when(rs.getString("track_normalized")).thenReturn("BON");
            data.add(rs);
        }
        rows(data.toArray(ResultSet[]::new));
        var p = service.calculer(course("PLAT"), List.of(A)).get(0);
        for (var c : List.of(DISTANCE, POIDS, DISTANCE_POIDS, HIPPODROME_DISTANCE_TERRAIN, CORDE))
            assertEquals(2, bilan(p, c).historique().disputees());
        assertEquals(1, bilan(p, DISTANCE_CORDE).historique().disputees());
        var wide = service.calculer(course("PLAT"), List.of(A), new Tolerances(201, BigDecimal.ZERO)).get(0);
        assertEquals(4, bilan(wide, DISTANCE).historique().disputees());
        assertEquals(0, bilan(wide, POIDS).historique().disputees());
    }
}
