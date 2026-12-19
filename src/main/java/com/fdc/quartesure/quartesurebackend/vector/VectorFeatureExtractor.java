package com.fdc.quartesure.quartesurebackend.vector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fdc.quartesure.quartesurebackend.vector.VectorModels.Extraction;
import com.fdc.quartesure.quartesurebackend.vector.VectorModels.Family;
import com.fdc.quartesure.quartesurebackend.vector.VectorModels.RaceVector;

import java.time.LocalDate;
import java.util.*;

/**
 * Vector Intelligence F2 : transforme le bloc {@code vectorInput} du Tracking Engine en vecteur de course.
 *
 * Regles : au moins 12 partants, au plus 1 cheval hors statistique sur >=, Cheval Perf informatif ;
 * on garde les 12 premiers du classement Cheval Perf (cases 1 a 12) en conservant leurs rangs dans
 * le classement COMPLET. Le numero PMU n'entre jamais dans le vecteur.
 */
public final class VectorFeatureExtractor {

    /** A incrementer a chaque changement de caracteristiques : evite de melanger deux modeles. */
    public static final String FEATURE_VERSION = "F2";

    public static final int SLOTS = 12;
    public static final int MIN_PARTANTS = 12;
    public static final int MAX_HORS_STAT = 1;

    /** Blocs (chacun de 12 cases) : indice Speed, indice Prediction, ecart vitesse, ecart poids, ecart jockey, corde. */
    public static final int BLOCKS = 6;
    public static final int DIM = BLOCKS * SLOTS;

    /**
     * Poids de chaque famille de criteres (hypothese de depart, a regler par backtest).
     * Cheval Perf n'y figure pas : c'est le referentiel, son indice est constant (1..12).
     */
    static final double[] BLOCK_SHARE = {0.10, 0.25, 0.25, 0.10, 0.10, 0.05};

    private VectorFeatureExtractor() {
    }

    public static Extraction extract(String courseKey, LocalDate raceDate, JsonNode in) {
        if (in == null || in.isMissingNode() || !"F2".equals(in.path("version").asText())) {
            return reject("vectorInput F2 absent");
        }
        JsonNode horsesNode = in.path("horses");
        int n = in.path("nbPartants").asInt(horsesNode.size());
        int horsStat = in.path("horsStat").asInt(Integer.MAX_VALUE);
        if (n < MIN_PARTANTS) {
            return reject(n + " partants (minimum " + MIN_PARTANTS + ")");
        }
        if (horsStat > MAX_HORS_STAT) {
            return reject(horsStat + " chevaux hors statistique (maximum " + MAX_HORS_STAT + ")");
        }
        if (!in.path("perfInformative").asBoolean(false)) {
            return reject("Cheval Perf sans information");
        }

        List<H> horses = new ArrayList<>();
        for (JsonNode h : horsesNode) {
            if (h.path("numPmu").canConvertToInt()) {
                horses.add(new H(h));
            }
        }
        if (horses.size() != n) {
            return reject("liste de chevaux incoherente");
        }

        // Cases : les 12 premiers de Cheval Perf
        H[] slots = new H[SLOTS];
        for (H h : horses) {
            if (h.perf != null && h.perf >= 1 && h.perf <= SLOTS) {
                if (slots[h.perf - 1] != null) {
                    return reject("rang Cheval Perf en double");
                }
                slots[h.perf - 1] = h;
            }
        }
        for (H s : slots) {
            if (s == null) {
                return reject("Top 12 Cheval Perf incomplet");
            }
        }

        // Statistiques du lot COMPLET (pas seulement des 12 cases)
        H leader = horses.stream().filter(h -> h.speedRank != null && h.speedRank == 1).findFirst().orElse(null);
        double[] speeds = horses.stream().filter(h -> h.speed != null).mapToDouble(h -> h.speed).toArray();
        double[] weights = horses.stream().filter(h -> h.weight != null).mapToDouble(h -> h.weight).toArray();
        double sdSpeed = std(speeds);
        double sdWeight = std(weights);

        boolean hasWeight = in.path("hasWeight").asBoolean(false);
        boolean hasCorde = in.path("hasCorde").asBoolean(false);
        double d = Math.max(1, n - 1);

        double[] v = new double[DIM];
        Arrays.fill(v, Double.NaN);
        for (int s = 0; s < SLOTS; s++) {
            H h = slots[s];
            if (h.speedRank != null) {
                v[idx(0, s)] = clamp((h.speedRank - 1) / d, 0, 1);
            }
            if (h.predictionRank != null) {
                v[idx(1, s)] = clamp((h.predictionRank - 1) / d, 0, 1);
            }
            // ecart de vitesse avec le premier du Speed Order, en ecarts-types du lot : [-1, 0]
            if (leader != null && h.speed != null && leader.speed != null && speeds.length >= 3) {
                v[idx(2, s)] = sdSpeed == 0 ? 0 : clamp((h.speed - leader.speed) / sdSpeed, -4, 0) / 4;
            }
            // ecart de poids avec le premier du Speed Order (signe conserve), en ecarts-types : [-1, 1]
            if (hasWeight && leader != null && h.weight != null && leader.weight != null && weights.length >= 3) {
                v[idx(3, s)] = sdWeight == 0 ? 0 : clamp((h.weight - leader.weight) / sdWeight, -3, 3) / 3;
            }
            // ecart de rang jockey avec le premier du Speed Order (signe conserve) : [-1, 1]
            if (leader != null && h.jockey != null && leader.jockey != null) {
                v[idx(4, s)] = clamp((h.jockey - leader.jockey) / d, -1, 1);
            }
            if (hasCorde && h.corde != null) {
                v[idx(5, s)] = clamp((h.corde - 1) / d, 0, 1);
            }
        }

        int[] nums = new int[SLOTS];
        for (int s = 0; s < SLOTS; s++) {
            nums[s] = slots[s].num;
        }
        Family fam = !hasWeight ? Family.TROT : (hasCorde ? Family.GALOP_CORDE : Family.GALOP);

        return new Extraction(new RaceVector(courseKey, raceDate, fam, n, horsStat, v, nums,
                orderBy(horses, h -> h.speedRank), orderBy(horses, h -> h.predictionRank)), null);
    }

    static int idx(int block, int slot) {
        return block * SLOTS + slot;
    }

    private static Extraction reject(String reason) {
        return new Extraction(null, reason);
    }

    private static List<Integer> orderBy(List<H> horses, java.util.function.Function<H, Integer> rank) {
        List<H> l = new ArrayList<>();
        for (H h : horses) {
            if (rank.apply(h) != null) {
                l.add(h);
            }
        }
        l.sort(Comparator.comparingInt(h -> rank.apply(h)));
        List<Integer> out = new ArrayList<>();
        for (H h : l) {
            out.add(h.num);
        }
        return out;
    }

    /** Un cheval du vectorInput. */
    private static final class H {
        final int num;
        final Integer perf, speedRank, predictionRank, jockey, corde;
        final Double speed, weight;

        H(JsonNode j) {
            num = j.path("numPmu").asInt();
            perf = intOrNull(j, "perfRank");
            speedRank = intOrNull(j, "speedRank");
            predictionRank = intOrNull(j, "predictionRank");
            jockey = intOrNull(j, "jockeyRank");
            corde = intOrNull(j, "cordeRank");
            speed = dblOrNull(j, "speed");
            weight = dblOrNull(j, "weight");
        }
    }

    private static Integer intOrNull(JsonNode j, String f) {
        return j.path(f).isNumber() ? j.path(f).asInt() : null;
    }

    private static Double dblOrNull(JsonNode j, String f) {
        return j.path(f).isNumber() && Double.isFinite(j.path(f).asDouble()) ? j.path(f).asDouble() : null;
    }

    private static double std(double[] a) {
        if (a.length < 2) {
            return 0;
        }
        double m = 0;
        for (double x : a) {
            m += x;
        }
        m /= a.length;
        double s = 0;
        for (double x : a) {
            s += (x - m) * (x - m);
        }
        return Math.sqrt(s / a.length);
    }

    private static double clamp(double x, double lo, double hi) {
        return Math.max(lo, Math.min(hi, x));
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

    /** Texte compact ; les valeurs manquantes sont ecrites "NaN". */
    public static String encode(double[] v) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(Double.isNaN(v[i]) ? "NaN" : String.format(Locale.ROOT, "%.5f", v[i]));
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
}
