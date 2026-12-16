package com.fdc.quartesure.quartesurebackend.vector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fdc.quartesure.quartesurebackend.vector.VectorModels.HorseVector;
import com.fdc.quartesure.quartesurebackend.vector.VectorModels.RaceVector;

import java.time.LocalDate;
import java.util.*;

/**
 * Transforme un CourseAnalysis (JSON du Tracking Engine) en vecteurs.
 * N'utilise que des informations disponibles AVANT la course. Le numero du cheval
 * n'entre jamais dans un vecteur.
 */
public final class VectorFeatureExtractor {

    /** A incrementer a chaque changement de caracteristiques : evite de melanger deux modeles. */
    public static final String FEATURE_VERSION = "F1";

    static final String[] DISCIPLINES =
            {"ATTELE", "MONTE", "PLAT", "HAIE", "STEEPLECHASE", "CROSS_COUNTRY"};

    /** Poids des dimensions du vecteur course : 6 disciplines, distance, partants, hors-stat, dispersion des cotes. */
    static final double[] RACE_WEIGHTS = {2, 2, 2, 2, 2, 2, 3, 2, 0.5, 1};

    /**
     * Poids des dimensions du vecteur cheval :
     * 0 speedOrder, 1 chevalPerf, 2 jockey, 3 poids, 4-6 speed par operateur (&lt;= == &gt;=),
     * 7 rang SafeTurf Prediction, 8 rang speed seul, 9 rang de cote, 10 log cote,
     * 11 cote relative, 12 divergence des classements, 13 part de donnees manquantes.
     */
    static final double[] HORSE_WEIGHTS =
            {2, 1.5, 1, 0.5, 1, 1.5, 1, 2, 2, 1.5, 2, 1, 1, 0.5};

    private VectorFeatureExtractor() {
    }

    public static RaceVector extract(
            String courseKey,
            LocalDate raceDate,
            String discipline,
            Integer distance,
            JsonNode analysis
    ) {
        JsonNode horsesNode = analysis.path("horses");
        if (!horsesNode.isArray() || horsesNode.isEmpty()) {
            return null;
        }

        int n = analysis.path("nbPartants").asInt(horsesNode.size());
        if (n < 2) {
            return null;
        }

        List<Integer> speedOnly = intList(analysis.path("speedOrderOnly"));
        List<Integer> predOnly = intList(analysis.path("predictionOrderOnly"));

        List<HorseVector> horses = horseVectors(horsesNode, n, speedOnly, predOnly);
        if (horses.isEmpty()) {
            return null;
        }

        int dist = distance == null ? 0 : distance;
        double[] raceVec = raceVector(discipline, dist, n, analysis, horses);

        return new RaceVector(courseKey, raceDate, discipline, dist, n,
                raceVec, horses, speedOnly, predOnly);
    }

    static double[] raceVector(
            String discipline, int distance, int n, JsonNode analysis, List<HorseVector> horses
    ) {
        double[] v = new double[RACE_WEIGHTS.length];
        String d = discipline == null ? "" : discipline.toUpperCase(Locale.ROOT);
        for (int i = 0; i < DISCIPLINES.length; i++) {
            v[i] = DISCIPLINES[i].equals(d) ? 1 : 0;
        }
        v[6] = clamp01(distance / 4500.0);
        v[7] = clamp01(n / 20.0);

        int horsStat = 0;
        JsonNode byOp = analysis.path("horsStatByOperator");
        if (byOp.isObject()) {
            for (JsonNode x : byOp) {
                horsStat = Math.max(horsStat, x.asInt(0));
            }
        }
        v[8] = clamp01(horsStat / (double) n);

        List<Double> cotes = new ArrayList<>();
        for (HorseVector h : horses) {
            if (h.cote() != null) {
                cotes.add(h.cote());
            }
        }
        v[9] = cotes.size() < 3 ? 0.5 : clamp01(stdDev(cotes) / mean(cotes) / 2.0);
        return v;
    }

    static List<HorseVector> horseVectors(
            JsonNode horsesNode, int n, List<Integer> speedOnly, List<Integer> predOnly
    ) {
        List<Double> cotes = new ArrayList<>();
        for (JsonNode h : horsesNode) {
            double c = h.path("cote").asDouble(0);
            if (c > 0) {
                cotes.add(c);
            }
        }
        double meanCote = cotes.isEmpty() ? 0 : mean(cotes);
        List<Double> sortedCotes = new ArrayList<>(cotes);
        Collections.sort(sortedCotes);

        List<HorseVector> out = new ArrayList<>();
        for (JsonNode h : horsesNode) {
            if (!h.path("numPmu").canConvertToInt()) {
                continue;
            }
            int num = h.path("numPmu").asInt();
            double[] v = new double[HORSE_WEIGHTS.length];
            List<Double> ranks = new ArrayList<>();
            int missing = 0;

            JsonNode r = h.path("ranks");
            JsonNode op = h.path("speedRanksByOperator");
            double[] rk = {
                    norm(r.path("speedOrder"), n),
                    norm(r.path("chevalPerf"), n),
                    norm(r.path("jockeyRang"), n),
                    norm(r.path("handicapPoids"), n),
                    norm(op.path("<="), n),
                    norm(op.path("=="), n),
                    norm(op.path(">="), n),
                    normPos(predOnly, num, n),
                    normPos(speedOnly, num, n)
            };
            for (int i = 0; i < rk.length; i++) {
                if (Double.isNaN(rk[i])) {
                    v[i] = 0.5;
                    missing++;
                } else {
                    v[i] = rk[i];
                    ranks.add(rk[i]);
                }
            }

            double c = h.path("cote").asDouble(0);
            Double cote = c > 0 ? c : null;
            if (cote == null) {
                v[9] = 0.5;
                v[10] = 0.5;
                v[11] = 0.5;
                missing++;
            } else {
                int pos = sortedCotes.indexOf(cote);
                v[9] = sortedCotes.size() < 2 ? 0.5 : pos / (double) (sortedCotes.size() - 1);
                v[10] = clamp01(Math.log(cote) / Math.log(100));
                v[11] = clamp01(cote / meanCote / 3.0);
            }

            v[12] = ranks.size() < 2 ? 0.5 : clamp01(stdDev(ranks) * 2);
            v[13] = missing / (double) (rk.length + 1);
            out.add(new HorseVector(num, v, cote));
        }
        return out;
    }

    /** Rang 1..n -> [0,1] ; NaN si absent. */
    private static double norm(JsonNode rank, int n) {
        if (rank == null || !rank.isNumber() || rank.asInt() <= 0) {
            return Double.NaN;
        }
        return n <= 1 ? 0 : clamp01((rank.asInt() - 1) / (double) (n - 1));
    }

    private static double normPos(List<Integer> order, int num, int n) {
        int i = order.indexOf(num);
        return i < 0 ? Double.NaN : (n <= 1 ? 0 : clamp01(i / (double) (n - 1)));
    }

    private static List<Integer> intList(JsonNode node) {
        List<Integer> l = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode x : node) {
                if (x.canConvertToInt()) {
                    l.add(x.asInt());
                }
            }
        }
        return l;
    }

    /**
     * Arrivee officielle ([[3],[7],[1,5],...], groupes = ex aequo) -> numPmu -> place.
     * Retourne une map vide si le format est invalide.
     */
    public static Map<Integer, Integer> parseFinish(JsonNode arrival) {
        Map<Integer, Integer> m = new LinkedHashMap<>();
        if (arrival == null || !arrival.isArray()) {
            return m;
        }
        int place = 1;
        for (JsonNode group : arrival) {
            if (!group.isArray() || group.isEmpty()) {
                return new LinkedHashMap<>();
            }
            for (JsonNode h : group) {
                if (!h.isIntegralNumber() || h.asInt() <= 0 || m.putIfAbsent(h.asInt(), place) != null) {
                    return new LinkedHashMap<>();
                }
            }
            place += group.size();
        }
        return m;
    }

    public static String encode(double[] v) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(String.format(Locale.ROOT, "%.5f", v[i]));
        }
        return sb.toString();
    }

    public static double[] decode(String s) {
        String[] p = s.split(",");
        double[] v = new double[p.length];
        for (int i = 0; i < p.length; i++) {
            v[i] = Double.parseDouble(p[i]);
        }
        return v;
    }

    static double clamp01(double x) {
        return Math.max(0, Math.min(1, x));
    }

    static double mean(List<Double> l) {
        double s = 0;
        for (double x : l) {
            s += x;
        }
        return s / l.size();
    }

    static double stdDev(List<Double> l) {
        double m = mean(l), s = 0;
        for (double x : l) {
            s += (x - m) * (x - m);
        }
        return Math.sqrt(s / l.size());
    }
}
