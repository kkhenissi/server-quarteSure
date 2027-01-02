package com.fdc.quartesure.quartesurebackend.individual;

import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static com.fdc.quartesure.quartesurebackend.individual.PerformanceNormalizer.label;

@Service
public class IndividualPalmaresService {
    private final NamedParameterJdbcTemplate jdbc;

    public IndividualPalmaresService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Course(LocalDate date, String discipline, Integer distance, String racecourseCode,
                         String terrain, String modeDepart) {}
    public record Partant(int numeroPmu, String chevalId, BigDecimal poidsKg, Integer corde, Integer recul) {}
    public record Tolerances(int metres, BigDecimal kg) {
        public static final Tolerances DEFAULT = new Tolerances(200, BigDecimal.valueOf(2));

        public Tolerances {
            if (metres < 0 || kg.signum() < 0) throw new IllegalArgumentException("Negative tolerance");
        }
    }

    public record Indicateurs(int disputees, int classees, int victoires, int top3, int top4, int top5,
                              int dai, int autresIncidents, int inconnus, Double couverture, Double fiabilite,
                              Double competitivite, Double regulariteTop4, Double regulariteTop5, Double tauxDai) {}
    // Both periods are null only when the target context is incomplete.
    public record Bilan(Configuration configuration, Indicateurs historique, Indicateurs douzeMois) {}
    public record Palmares(Partant partant, List<Bilan> bilans) {}

    private enum Critere { DISTANCE, HIPPODROME, RECUL, MODE_DEPART, POIDS, TERRAIN, CORDE }

    public enum Configuration {
        GLOBAL, DISTANCE(Critere.DISTANCE), HIPPODROME(Critere.HIPPODROME), HIPPODROME_DISTANCE(Critere.HIPPODROME, Critere.DISTANCE),
        RECUL(Critere.RECUL), DISTANCE_RECUL(Critere.DISTANCE, Critere.RECUL),
        DISTANCE_RECUL_MODE_DEPART(Critere.DISTANCE, Critere.RECUL, Critere.MODE_DEPART),
        HIPPODROME_DISTANCE_MODE_DEPART(Critere.HIPPODROME, Critere.DISTANCE, Critere.MODE_DEPART),
        POIDS(Critere.POIDS), DISTANCE_POIDS(Critere.DISTANCE, Critere.POIDS),
        HIPPODROME_DISTANCE_POIDS(Critere.HIPPODROME, Critere.DISTANCE, Critere.POIDS),
        TERRAIN(Critere.TERRAIN), DISTANCE_TERRAIN(Critere.DISTANCE, Critere.TERRAIN),
        HIPPODROME_DISTANCE_TERRAIN(Critere.HIPPODROME, Critere.DISTANCE, Critere.TERRAIN),
        CORDE(Critere.CORDE), DISTANCE_CORDE(Critere.DISTANCE, Critere.CORDE);

        private final Set<Critere> required;
        Configuration(Critere... criteria) { required = Set.of(criteria); }

        static Set<Configuration> applicable(String discipline) {
            var result = EnumSet.of(GLOBAL, DISTANCE, HIPPODROME, HIPPODROME_DISTANCE);
            switch (discipline) {
                case "ATTELE", "TROT_ATTELE" -> result.addAll(EnumSet.of(RECUL, DISTANCE_RECUL, DISTANCE_RECUL_MODE_DEPART,
                        HIPPODROME_DISTANCE_MODE_DEPART));
                case "MONTE", "TROT_MONTE" -> result.addAll(EnumSet.of(POIDS, DISTANCE_POIDS,
                        DISTANCE_RECUL, HIPPODROME_DISTANCE_POIDS));
                case "PLAT", "HAIE", "STEEPLECHASE", "CROSS" -> {
                    result.addAll(EnumSet.of(POIDS, DISTANCE_POIDS, TERRAIN, DISTANCE_TERRAIN,
                            HIPPODROME_DISTANCE_TERRAIN));
                    if ("PLAT".equals(discipline)) result.addAll(EnumSet.of(CORDE, DISTANCE_CORDE));
                }
                default -> throw new IllegalArgumentException("Unsupported discipline: " + discipline);
            }
            return result;
        }
    }

    private static final String HISTORY = """
            SELECT cheval_id, race_date, distance, racecourse_code, track_normalized, starting_mode,
                   runner_calculated_weight, rail_position, setback_meters, setback_suspicious,
                   arrival_status, runner_rank, runners_count
            FROM cheval_performance
            WHERE cheval_id IN (:ids) AND discipline = :discipline AND race_date < :date
            """;

    public List<Palmares> calculer(Course course, List<Partant> partants) {
        return calculer(course, partants, Tolerances.DEFAULT);
    }

    public List<Palmares> calculer(Course course, List<Partant> partants, Tolerances tolerance) {
        if (partants.isEmpty()) return List.of();
        String discipline = label(course.discipline());
        var configs = Configuration.applicable(discipline);
        var since = course.date().minusMonths(12);
        var horses = new LinkedHashMap<String, Horse>();
        for (var p : partants) {
            if (p.chevalId() == null || p.chevalId().isBlank() || horses.containsKey(p.chevalId()))
                throw new IllegalArgumentException("Missing or duplicate cheval_id");
            horses.put(p.chevalId(), new Horse(p, Context.target(course, p), configs));
        }
        var params = Map.of("ids", horses.keySet(), "discipline", discipline, "date", course.date());
        jdbc.query(HISTORY, params, (RowCallbackHandler) rs -> {
            String status = label(rs.getString("arrival_status"));
            if ("NON_PARTANT".equals(status) || "NP".equals(status) || "NON PARTANT".equals(status)) return;
            var context = new Context(rs.getObject("distance", Integer.class), rs.getString("racecourse_code"),
                    rs.getString("track_normalized"), rs.getString("starting_mode"),
                    rs.getBigDecimal("runner_calculated_weight"), rs.getObject("rail_position", Integer.class),
                    rs.getBoolean("setback_suspicious") ? null : rs.getObject("setback_meters", Integer.class));
            var outcome = new Outcome(status, rs.getObject("runner_rank", Integer.class),
                    rs.getObject("runners_count", Integer.class));
            horses.get(rs.getString("cheval_id")).add(context, tolerance, outcome,
                    !rs.getObject("race_date", LocalDate.class).isBefore(since));
        });
        return horses.values().stream().map(Horse::result).toList();
    }

    private record Context(Integer distance, String code, String terrain, String mode,
                           BigDecimal poids, Integer corde, Integer recul) {
        static Context target(Course c, Partant p) {
            return new Context(c.distance(), c.racecourseCode(), label(c.terrain()), label(c.modeDepart()),
                    p.poidsKg(), p.corde(), p.recul());
        }

        private static boolean known(String s) {
            return s != null && !s.isBlank() && !"UNKNOWN".equalsIgnoreCase(s);
        }

        EnumSet<Critere> matching(Context other, Tolerances tolerance) {
            var matches = EnumSet.noneOf(Critere.class);
            if (distance != null && distance > 0 && other.distance != null && other.distance > 0
                    && Math.abs(distance - other.distance) <= tolerance.metres()) matches.add(Critere.DISTANCE);
            if (known(code) && code.equals(other.code)) matches.add(Critere.HIPPODROME);
            if (known(terrain) && terrain.equals(other.terrain)) matches.add(Critere.TERRAIN);
            if (known(mode) && mode.equals(other.mode)) matches.add(Critere.MODE_DEPART);
            if (poids != null && poids.signum() > 0 && other.poids != null && other.poids.signum() > 0
                    && poids.subtract(other.poids).abs().compareTo(tolerance.kg()) <= 0) matches.add(Critere.POIDS);
            if (corde != null && corde > 0 && corde.equals(other.corde)) matches.add(Critere.CORDE);
            if (recul != null && recul >= 0 && recul.equals(other.recul)) matches.add(Critere.RECUL);
            return matches;
        }
    }

    private static class Horse {
        final Partant runner;
        final Context target;
        final Map<Configuration, Periods> periods = new EnumMap<>(Configuration.class);

        Horse(Partant runner, Context target, Set<Configuration> configs) {
            this.runner = runner;
            this.target = target;
            var available = target.matching(target, Tolerances.DEFAULT);
            for (var c : configs)
                periods.put(c, available.containsAll(c.required) ? new Periods(new Counts(), new Counts()) : null);
        }

        void add(Context past, Tolerances tolerance, Outcome outcome, boolean recent) {
            var matches = target.matching(past, tolerance);
            periods.forEach((c, pair) -> {
                if (pair != null && matches.containsAll(c.required)) {
                    pair.all.add(outcome);
                    if (recent) pair.recent.add(outcome);
                }
            });
        }

        Palmares result() {
            return new Palmares(runner, periods.entrySet().stream().map(entry -> {
                var pair = entry.getValue();
                return pair == null ? new Bilan(entry.getKey(), null, null)
                        : new Bilan(entry.getKey(), pair.all.result(), pair.recent.result());
            }).toList());
        }
    }

    private record Periods(Counts all, Counts recent) {}
    private record Outcome(String status, Integer rank, Integer runners) {}

    private static class Counts {
        int starts, ranked, wins, top3, top4, top5, dai, incidents, unknown;

        void add(Outcome o) {
            starts++;
            switch (o.status == null ? "" : o.status) {
                case "DAI", "DISQUALIFIE_POUR_ALLURE_IRREGULIERE" -> dai++;
                case "ARRETE", "TOMBE", "TOMBE_JOCKEY", "DEROBE", "DISQUALIFIE", "DISTANCE",
                        "RETROGRADE_SANS_CLASSEMENT", "REFUSE", "DESARCONNE" -> incidents++;
                case "PLACE", "" -> {
                    if (o.rank == null || o.rank <= 0 || (o.runners != null && o.runners > 0 && o.rank > o.runners)) {
                        unknown++;
                        return;
                    }
                    ranked++;
                    if (o.rank == 1) wins++;
                    if (o.rank <= 3) top3++;
                    if (o.rank <= 4) top4++;
                    if (o.rank <= 5) top5++;
                }
                default -> unknown++;
            }
        }

        private static Double percent(int n, int d) { return d == 0 ? null : 100.0 * n / d; }

        Indicateurs result() {
            int known = starts - unknown;
            return new Indicateurs(starts, ranked, wins, top3, top4, top5, dai, incidents, unknown,
                    percent(known, starts), percent(ranked, known), percent(top4, ranked),
                    percent(top4, known), percent(top5, known), percent(dai, starts));
        }
    }
}
