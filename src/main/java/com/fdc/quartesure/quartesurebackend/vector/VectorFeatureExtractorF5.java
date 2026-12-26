package com.fdc.quartesure.quartesurebackend.vector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fdc.quartesure.quartesurebackend.vector.VectorModels.Family;
import com.fdc.quartesure.quartesurebackend.vector.VectorModelsF5.*;

import java.time.LocalDate;
import java.util.*;

/**
 * Extracteur F5, independant de F4. Deux etapes :
 * 1. {@link #buildStoredInput} : vectorInput F4 (rangs, vitesses, poids, corde) + donnees brutes (ferrure, recul, mode de
 *    depart) -> JSON F5 stocke dans vector_race_profile (feature_version F5) ;
 * 2. {@link #extract} : JSON F5 -> course F5 (une ligne par index Cheval Perf, tous les partants).
 * Aucune valeur n'est inventee : donnee absente ou inexploitable = manquante.
 */
public final class VectorFeatureExtractorF5 {

    public static final int MIN_PARTANTS = 8;
    public static final int MAX_HORS_STAT = 1;
    /** Ecart relatif de vitesse au-dela duquel la valeur est consideree aberrante (case manquante). */
    static final double MAX_ABS_GAP = 0.5;
    /** Recul plausible maximal (metres) par rapport a la distance officielle de la course. */
    static final double MAX_RECUL = 500;

    private VectorFeatureExtractorF5() {
    }

    /** Donnees brutes d'un partant (current_course_string_format ou programme du jour). */
    public record RawHorse(String deferre, Double handicapDistance) {
    }

    /** Complements de course : distance officielle, mode de depart (null = inconnu, jamais deduit). */
    public record Extra(Double distance, String startMode, String startModeSource, Map<Integer, RawHorse> horses) {
        public static Extra none() {
            return new Extra(null, null, null, Map.of());
        }
    }

    public static Family familyOf(String discipline, boolean hasCorde) {
        return switch (discipline == null ? "" : discipline) {
            case "ATTELE" -> Family.TROT_ATTELE;
            case "MONTE" -> Family.TROT_MONTE;
            case "PLAT" -> hasCorde ? Family.PLAT_CORDE : Family.PLAT;
            case "HAIE" -> Family.HAIE;
            case "STEEPLECHASE" -> Family.STEEPLECHASE;
            case "CROSS" -> Family.CROSS;
            default -> null;
        };
    }

    /** Blocs applicables a une famille (le poids n'existe ni en attele ni en monte ; la corde seulement au plat < 1900 m). */
    public static Blk[] blocksOf(Family f) {
        return switch (f) {
            case PLAT_CORDE -> new Blk[]{Blk.S, Blk.G, Blk.W, Blk.C};
            case TROT_ATTELE, TROT_MONTE -> new Blk[]{Blk.S, Blk.G, Blk.R, Blk.F};
            default -> new Blk[]{Blk.S, Blk.G, Blk.W};
        };
    }

    public static String normStartMode(String s) {
        if (s == null) {
            return null;
        }
        String u = s.trim().toUpperCase(Locale.ROOT);
        return u.equals("AUTOSTART") || u.equals("VOLTE") ? u : null;
    }

    // ------------------------------------------------------------------
    // 1. JSON F5 stocke
    // ------------------------------------------------------------------

    public static ObjectNode buildStoredInput(ObjectMapper m, JsonNode f4, Extra extra) {
        ObjectNode o = m.createObjectNode();
        o.put("f5Version", 1);
        o.put("discipline", f4.path("discipline").asText(""));
        o.put("nbPartants", f4.path("nbPartants").asInt(f4.path("horses").size()));
        o.put("horsStat", f4.path("horsStat").asInt(Integer.MAX_VALUE));
        o.put("hasCorde", f4.path("hasCorde").asBoolean(false));
        o.put("hasWeight", f4.path("hasWeight").asBoolean(false));
        o.put("perfInformative", f4.path("perfInformative").asBoolean(false));
        if (extra.distance() != null && Double.isFinite(extra.distance()) && extra.distance() > 0) {
            o.put("distance", extra.distance());
        } else {
            o.putNull("distance");
        }
        String sm = normStartMode(extra.startMode());
        if (sm == null) {
            o.putNull("startMode");
        } else {
            o.put("startMode", sm);
            o.put("startModeSource", extra.startModeSource() == null ? "" : extra.startModeSource());
        }
        boolean distOk = extra.distance() != null && extra.distance() > 0;
        o.put("reculStatus", distOk ? "OK" : "DISTANCE_REFERENCE_ABSENTE");

        ArrayNode hs = o.putArray("horses");
        for (JsonNode h : f4.path("horses")) {
            ObjectNode r = hs.addObject();
            int num = h.path("numPmu").asInt();
            r.put("numPmu", num);
            copyNum(r, h, "perfRank", "cp");
            copyNum(r, h, "speedRank", "speedRank");
            copyNum(r, h, "speed", "speed");
            copyNum(r, h, "weight", "weight");
            copyNum(r, h, "cordeRank", "cordeRank");
            RawHorse raw = extra.horses().get(num);
            String def = raw == null || raw.deferre() == null || raw.deferre().isBlank()
                    ? null : raw.deferre().trim().toUpperCase(Locale.ROOT);
            if (def == null) {
                r.putNull("deferre");
            } else {
                r.put("deferre", def);
            }
            Double hd = raw == null ? null : raw.handicapDistance();
            if (hd == null || !Double.isFinite(hd)) {
                r.putNull("handicapDistance");
                r.putNull("recul");
            } else {
                r.put("handicapDistance", hd);
                double recul = distOk ? hd - extra.distance() : Double.NaN;
                if (Double.isFinite(recul) && recul >= 0 && recul <= MAX_RECUL) {
                    r.put("recul", recul);
                } else {
                    r.putNull("recul"); // distance de reference absente ou valeur incoherente : jamais devine
                }
            }
        }
        return o;
    }

    private static void copyNum(ObjectNode to, JsonNode from, String src, String dst) {
        JsonNode v = from.path(src);
        if (v.isNumber() && Double.isFinite(v.asDouble())) {
            to.set(dst, v);
        } else {
            to.putNull(dst);
        }
    }

    // ------------------------------------------------------------------
    // 2. Course F5
    // ------------------------------------------------------------------

    public static F5Extraction extract(String courseKey, LocalDate raceDate, JsonNode in, double covBlock) {
        if (in == null || in.path("f5Version").asInt(0) != 1) {
            return reject("entree F5 absente");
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
            return reject("Cheval Perf sans information (classement non exploitable)");
        }
        boolean hasCorde = in.path("hasCorde").asBoolean(false);
        boolean hasWeight = in.path("hasWeight").asBoolean(false);
        Family fam = familyOf(in.path("discipline").asText(""), hasCorde);
        if (fam == null) {
            return reject("discipline absente ou inconnue");
        }
        if (horsesNode.size() != n) {
            return reject("liste de chevaux incoherente");
        }

        // Une ligne par index CP : les index doivent etre 1..n sans trou ni doublon (non-partants deja retires)
        JsonNode[] byCp = new JsonNode[n];
        for (JsonNode h : horsesNode) {
            int cp = h.path("cp").isNumber() ? h.path("cp").asInt() : -1;
            if (cp < 1 || cp > n || byCp[cp - 1] != null) {
                return reject("index Cheval Perf non consecutifs");
            }
            byCp[cp - 1] = h;
        }

        int[] nums = new int[n];
        boolean[] hsIdx = new boolean[n];
        double[] speedRank = nan(n), speed = nan(n), weight = nan(n), corde = nan(n), recul = nan(n);
        String[] ferrure = new String[n];
        int m = 0;
        for (int i = 0; i < n; i++) {
            JsonNode h = byCp[i];
            nums[i] = h.path("numPmu").asInt();
            speedRank[i] = numOrNaN(h, "speedRank");
            speed[i] = numOrNaN(h, "speed");
            weight[i] = numOrNaN(h, "weight");
            corde[i] = numOrNaN(h, "cordeRank");
            recul[i] = numOrNaN(h, "recul");
            JsonNode d = h.path("deferre");
            ferrure[i] = d.isTextual() && !d.asText().isBlank() ? d.asText() : null;
            hsIdx[i] = Double.isNaN(speedRank[i]);
            if (!hsIdx[i]) {
                m++;
            }
        }
        Map<String, String> notes = new LinkedHashMap<>();
        EnumMap<Blk, double[]> num = new EnumMap<>(Blk.class);

        // S : rang Speed normalise sur les chevaux classes
        double[] s = nan(n);
        if (m >= 3) {
            for (int i = 0; i < n; i++) {
                if (!hsIdx[i]) {
                    s[i] = clamp((speedRank[i] - 1) / (m - 1.0), 0, 1);
                }
            }
        }
        num.put(Blk.S, s);

        // G : ecart relatif au leader du Speed Order, E = (V - Vleader) / Vleader
        double[] g = nan(n);
        int leader = -1;
        for (int i = 0; i < n; i++) {
            if (speedRank[i] == 1) {
                leader = i;
            }
        }
        if (leader < 0 || !(speed[leader] > 0) || !Double.isFinite(speed[leader])) {
            notes.put("G", "leader du Speed Order absent ou vitesse invalide");
        } else {
            for (int i = 0; i < n; i++) {
                if (!Double.isNaN(speed[i]) && !hsIdx[i]) {
                    double e = (speed[i] - speed[leader]) / speed[leader];
                    g[i] = Double.isFinite(e) && Math.abs(e) <= MAX_ABS_GAP ? e : Double.NaN;
                }
            }
        }
        num.put(Blk.G, g);

        // W : rang poids (poids le plus faible = rang 1, egalite = meme rang minimal), normalise sur les poids valides
        double[] w = nan(n);
        boolean weightFamily = fam != Family.TROT_ATTELE && fam != Family.TROT_MONTE;
        if (weightFamily && hasWeight) {
            int nw = 0;
            double first = Double.NaN;
            boolean allEqual = true;
            for (int i = 0; i < n; i++) {
                if (weight[i] > 0 && Double.isFinite(weight[i])) {
                    nw++;
                    if (Double.isNaN(first)) {
                        first = weight[i];
                    } else if (weight[i] != first) {
                        allEqual = false;
                    }
                }
            }
            if (nw >= 3 && !allEqual) {
                for (int i = 0; i < n; i++) {
                    if (weight[i] > 0 && Double.isFinite(weight[i])) {
                        int lighter = 0;
                        for (int j = 0; j < n; j++) {
                            if (weight[j] > 0 && weight[j] < weight[i]) {
                                lighter++;
                            }
                        }
                        w[i] = lighter / (nw - 1.0);
                    }
                }
            } else {
                notes.put("W", "poids absents, insuffisants ou tous identiques");
            }
        }
        num.put(Blk.W, w);

        // C : rang de corde (plat < 1900 m)
        double[] c = nan(n);
        if (fam == Family.PLAT_CORDE) {
            for (int i = 0; i < n; i++) {
                if (!Double.isNaN(corde[i])) {
                    c[i] = clamp((corde[i] - 1) / (n - 1.0), 0, 1);
                }
            }
        }
        num.put(Blk.C, c);
        num.put(Blk.R, recul);

        // Blocs actifs : applicables a la famille et renseignes pour au moins covBlock des chevaux concernes
        Set<Blk> active = EnumSet.noneOf(Blk.class);
        int notHs = n - (n - m);
        for (Blk b : blocksOf(fam)) {
            double[] arr = b == Blk.F ? null : num.get(b);
            int present = 0;
            for (int i = 0; i < n; i++) {
                boolean ok = b == Blk.F ? ferrure[i] != null : !Double.isNaN(arr[i]);
                if (ok) {
                    present++;
                }
            }
            int expected = (b == Blk.S || b == Blk.G) ? Math.max(1, notHs) : n;
            if (present / (double) expected >= covBlock) {
                active.add(b);
            } else if (!notes.containsKey(b.name())) {
                notes.put(b.name(), "renseigne pour " + present + "/" + expected + " chevaux (minimum " + Math.round(covBlock * 100) + " %)");
            }
        }

        List<Integer> speedTop = new ArrayList<>();
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        Arrays.sort(order, Comparator.comparingDouble(i -> Double.isNaN(speedRank[i]) ? Double.MAX_VALUE : speedRank[i]));
        for (int i = 0; i < n && speedTop.size() < 4; i++) {
            if (!Double.isNaN(speedRank[order[i]])) {
                speedTop.add(nums[order[i]]);
            }
        }

        String sm = normStartMode(in.path("startMode").isTextual() ? in.path("startMode").asText() : null);
        return new F5Extraction(new F5Race(courseKey, raceDate, fam, n, horsStat, sm,
                sm == null ? null : in.path("startModeSource").asText(""), nums, hsIdx, num, ferrure, active, speedTop, notes), null);
    }

    private static F5Extraction reject(String reason) {
        return new F5Extraction(null, reason);
    }

    private static double[] nan(int n) {
        double[] a = new double[n];
        Arrays.fill(a, Double.NaN);
        return a;
    }

    private static double numOrNaN(JsonNode j, String f) {
        JsonNode v = j.path(f);
        return v.isNumber() && Double.isFinite(v.asDouble()) ? v.asDouble() : Double.NaN;
    }

    private static double clamp(double x, double lo, double hi) {
        return Math.max(lo, Math.min(hi, x));
    }
}
