package com.fdc.quartesure.quartesurebackend.vector;

import com.fdc.quartesure.quartesurebackend.vector.VectorModels.Family;
import com.fdc.quartesure.quartesurebackend.vector.VectorModelsF5.*;

import java.util.*;

/**
 * Moteur F5 : peu de courses tres similaires (comparaison index Cheval Perf par index), puis convergence ponderee de leurs
 * arrivees. Independant de F4, sans aucune cote, sans hasard. Les seuils ne sont jamais abaisses : abstention sinon.
 *
 * Similarite (par course historique H, cible T) :
 *   s_f(i) = max(0, 1 - |a_i - b_i| / sigma_f)  (numerique, sigma = P90 calibre)  |  1[a_i = b_i]  (ferrure)
 *   S_f = moyenne de s_f(i) sur les index renseignes des deux courses ; C_f = comparables / index applicables de T
 *   bloc retenu si C_f >= covBlock ; S = somme(w_f S_f) / somme(w_f) sur les blocs retenus ;
 *   C = somme(w_f C_f retenus) / somme(w_f des blocs actifs de T) >= covGlobal ; G toujours retenu ; minimum de blocs par famille.
 * Convergence : points 3/2/2/1/0 (1er / 2e / 3e / 4e / autre), poids w = (S - theta + eps) / (1 - theta + eps) > 0,
 *   score(cp) = somme(w * points) / (3 * somme(w)) : indice de convergence, pas une probabilite.
 */
public final class VectorEngineF5 {

    private VectorEngineF5() {
    }

    /** Poids initiaux (hypotheses a calibrer). La position de depart autostart n'est pas exploitee (applicabilite non etablie). */
    static Map<Blk, Double> defaultWeights(Family f) {
        EnumMap<Blk, Double> w = new EnumMap<>(Blk.class);
        switch (f) {
            case PLAT, PLAT_CORDE -> {
                w.put(Blk.S, 0.15);
                w.put(Blk.G, 0.30);
                w.put(Blk.W, 0.30);
                w.put(Blk.C, 0.25);
            }
            case TROT_ATTELE -> {
                w.put(Blk.S, 0.15);
                w.put(Blk.G, 0.30);
                w.put(Blk.R, 0.25);
                w.put(Blk.F, 0.10);
            }
            case TROT_MONTE -> {
                w.put(Blk.S, 0.15);
                w.put(Blk.G, 0.35);
                w.put(Blk.R, 0.30);
                w.put(Blk.F, 0.20);
            }
            default -> {
                w.put(Blk.S, 0.15);
                w.put(Blk.G, 0.35);
                w.put(Blk.W, 0.50);
            }
        }
        return w;
    }

    static int minBlocks(Family f) {
        return switch (f) {
            case HAIE, STEEPLECHASE, CROSS -> 2;
            default -> 3;
        };
    }

    /** Echelle par defaut (echelle nulle, echantillon insuffisant). */
    static double defaultSigma(Blk b) {
        return switch (b) {
            case G -> 0.08;
            case R -> 50;
            default -> 0.45;
        };
    }

    static String key(Family f, Blk b) {
        return f.name() + "|" + b.name();
    }

    static double sigma(F5Scales sc, Family f, Blk b) {
        Double s = sc == null ? null : sc.sigma().get(key(f, b));
        return s == null || !(s > 1e-9) ? defaultSigma(b) : s;
    }

    /** Candidate retenue par les filtres durs, couverture et similarite. */
    public record Cand(F5Hist h, double sim, double cov, EnumMap<Blk, double[]> blocks) {
    }

    /** Candidates triees (similarite decroissante, courseKey croissant) + entonnoir chiffre. */
    public record Ranked(Map<String, Integer> funnel, List<Cand> cands, String blocked) {
    }

    /** Filtres durs puis similarite. {@code minSim} : on ne garde que les candidates au-dessus (calibration : theta le plus bas teste). */
    public static Ranked rank(F5Race t, List<F5Hist> pool, F5Params p, F5Scales sc, double minSim) {
        Map<String, Integer> funnel = new LinkedHashMap<>();
        funnel.put("candidates", pool.size());
        if (!t.active().contains(Blk.G)) {
            funnel.put("memeFamille", 0);
            return new Ranked(funnel, List.of(), "ecart de vitesse indisponible pour la course analysee"
                    + (t.notes().containsKey("G") ? " (" + t.notes().get("G") + ")" : ""));
        }
        boolean attele = t.family() == Family.TROT_ATTELE;
        if (attele && p.startMode() == StartMode.STRICT && t.startMode() == null) {
            funnel.put("memeFamille", 0);
            return new Ranked(funnel, List.of(), "mode de depart (autostart / volte) inconnu : mode strict impossible");
        }
        Map<Blk, Double> w = new EnumMap<>(Blk.class);
        w.putAll(defaultWeights(t.family()));
        if (t.family() == Family.TROT_ATTELE && p.weightOverride() != null) {
            p.weightOverride().forEach((b, v) -> {
                if (w.containsKey(b) && v != null && v >= 0) {
                    w.put(b, v);
                }
            });
        }
        double wActive = 0;
        for (Blk b : t.active()) {
            wActive += w.getOrDefault(b, 0.0);
        }

        int same = 0, modeOk = 0, hsOk = 0, covOk = 0;
        List<Cand> out = new ArrayList<>();
        for (F5Hist h : pool) {
            F5Race r = h.race();
            if (r.family() != t.family() || r.n() != t.n() || r.courseKey().equals(t.courseKey())
                    || !r.raceDate().isBefore(t.raceDate()) || h.finish().isEmpty()) {
                continue;
            }
            same++;
            if (attele && p.startMode() == StartMode.STRICT && !Objects.equals(r.startMode(), t.startMode())) {
                continue;
            }
            modeOk++;
            if (r.horsStat() > VectorFeatureExtractorF5.MAX_HORS_STAT) {
                continue;
            }
            hsOk++;
            Cand c = similarity(t, h, w, wActive, p, sc);
            if (c == null) {
                continue;
            }
            covOk++;
            if (c.sim() >= minSim) {
                out.add(c);
            }
        }
        out.sort((a, b) -> {
            int d = Double.compare(b.sim(), a.sim());
            return d != 0 ? d : a.h().race().courseKey().compareTo(b.h().race().courseKey());
        });
        funnel.put("memeFamille", same);
        funnel.put("modeDepartOk", modeOk);
        funnel.put("horsStatOk", hsOk);
        funnel.put("couvertureOk", covOk);
        funnel.put("similariteOk", out.size());
        return new Ranked(funnel, out, null);
    }

    private static Cand similarity(F5Race t, F5Hist hist, Map<Blk, Double> w, double wActive, F5Params p, F5Scales sc) {
        F5Race h = hist.race();
        EnumMap<Blk, double[]> blocks = new EnumMap<>(Blk.class);
        double sumW = 0, sumWS = 0, sumWC = 0;
        int kept = 0;
        boolean gKept = false;
        for (Blk b : t.active()) {
            double wf = w.getOrDefault(b, 0.0);
            if (wf <= 0) {
                continue;
            }
            int napp = 0, both = 0;
            double acc = 0;
            double sg = sigma(sc, t.family(), b);
            for (int i = 0; i < t.n(); i++) {
                boolean tp = present(t, b, i);
                if (!tp) {
                    continue;
                }
                napp++;
                if (!present(h, b, i)) {
                    continue;
                }
                both++;
                if (b == Blk.F) {
                    acc += t.ferrure()[i].equals(h.ferrure()[i]) ? 1 : 0;
                } else {
                    acc += Math.max(0, 1 - Math.abs(t.num().get(b)[i] - h.num().get(b)[i]) / sg);
                }
            }
            if (napp == 0) {
                continue;
            }
            double cf = both / (double) napp;
            if (cf < p.covBlock() || both == 0) {
                continue; // bloc non retenu pour cette paire : la couverture globale en tiendra compte
            }
            double sf = acc / both;
            blocks.put(b, new double[]{sf, cf});
            sumW += wf;
            sumWS += wf * sf;
            sumWC += wf * cf;
            kept++;
            if (b == Blk.G) {
                gKept = true;
            }
        }
        if (!gKept || kept < minBlocks(t.family()) || sumW <= 0 || wActive <= 0) {
            return null;
        }
        double cov = sumWC / wActive;
        if (cov < p.covGlobal()) {
            return null;
        }
        return new Cand(hist, sumWS / sumW, cov, blocks);
    }

    private static boolean present(F5Race r, Blk b, int i) {
        return b == Blk.F ? r.ferrure()[i] != null : !Double.isNaN(r.num().get(b)[i]);
    }

    /** Selection des voisins et convergence ; abstention si les conditions ne sont pas reunies. */
    public static F5Result converge(F5Race t, Ranked rk, F5Params p, Map<String, String> temporal) {
        String smc = p.startMode().name();
        List<String> act = t.active().stream().map(Enum::name).toList();
        if (rk.blocked() != null) {
            return result(t, "NON_VECTORISABLE", rk.blocked(), smc, rk.funnel(), List.of(), p, act, temporal);
        }
        List<Cand> sel = new ArrayList<>();
        for (Cand c : rk.cands()) {
            if (c.sim() >= p.theta() && sel.size() < p.kMax()) {
                sel.add(c);
            }
        }
        long above = rk.cands().stream().filter(c -> c.sim() >= p.theta()).count();
        if (sel.size() < p.kMin()) {
            return result(t, "ABSTENTION", "Similarite insuffisante : " + above + " course(s) >= " + pct(p.theta())
                    + " avec couverture suffisante (minimum " + p.kMin() + ")", smc, rk.funnel(), List.of(), p, act, temporal);
        }

        int n = t.n();
        double[] sc = new double[n], winW = new double[n], t3W = new double[n];
        int[] c4 = new int[n], c3 = new int[n], cw = new int[n];
        double sumW = 0;
        List<F5Neighbour> neigh = new ArrayList<>();
        double sumSim = 0, minSim = 1, sumCov = 0;
        for (Cand c : sel) {
            double wn = (c.sim() - p.theta() + p.epsilon()) / (1 - p.theta() + p.epsilon());
            sumW += wn;
            F5Race h = c.h().race();
            Map<Integer, Integer> cpOfNum = new HashMap<>();
            for (int i = 0; i < n; i++) {
                cpOfNum.put(h.nums()[i], i);
            }
            List<int[]> top4 = new ArrayList<>();
            for (Map.Entry<Integer, Integer> e : c.h().finish().entrySet()) {
                Integer cp = cpOfNum.get(e.getKey());
                int place = e.getValue();
                if (cp == null || place > 4) {
                    continue;
                }
                int pts = place == 1 ? 3 : place <= 3 ? 2 : 1;
                sc[cp] += wn * pts;
                c4[cp]++;
                if (place <= 3) {
                    c3[cp]++;
                    t3W[cp] += wn;
                }
                if (place == 1) {
                    cw[cp]++;
                    winW[cp] += wn;
                }
                top4.add(new int[]{place, cp + 1});
            }
            top4.sort(Comparator.<int[]>comparingInt(a -> a[0]).thenComparingInt(a -> a[1]));
            Map<String, Double> bl = new LinkedHashMap<>();
            c.blocks().forEach((b, v) -> bl.put(b.name(), round(v[0])));
            neigh.add(new F5Neighbour(h.courseKey(), h.raceDate(), round(c.sim()), round(c.cov()), bl,
                    top4.stream().map(a -> a[1]).toList(), describe(h)));
            sumSim += c.sim();
            minSim = Math.min(minSim, c.sim());
            sumCov += c.cov();
        }
        List<F5Horse> ranking = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            ranking.add(new F5Horse(t.nums()[i], i + 1, round(sc[i] / (3 * sumW)), c4[i], c3[i], cw[i]));
        }
        // departage deterministe : score, victoires ponderees, Top 3 pondere, index CP le plus petit
        Integer[] ord = new Integer[n];
        for (int i = 0; i < n; i++) {
            ord[i] = i;
        }
        Arrays.sort(ord, (a, b) -> {
            int d = Double.compare(sc[b], sc[a]);
            if (d != 0) {
                return d;
            }
            d = Double.compare(winW[b], winW[a]);
            if (d != 0) {
                return d;
            }
            d = Double.compare(t3W[b], t3W[a]);
            return d != 0 ? d : Integer.compare(a, b);
        });
        List<F5Horse> sorted = new ArrayList<>();
        for (Integer i : ord) {
            sorted.add(ranking.get(i));
        }
        F5Result base = result(t, "OK", null, smc, rk.funnel(), neigh, p, act, temporal);
        return new F5Result(base.courseKey(), "OK", null, base.startModeConfig(), base.startMode(), base.funnel(),
                sel.size(), round(sumSim / sel.size()), round(minSim), round(sumCov / sel.size()), act, sorted,
                sorted.stream().limit(4).map(F5Horse::numPmu).toList(), neigh, temporal, describe(t));
    }

    private static F5Result result(F5Race t, String status, String reason, String smc, Map<String, Integer> funnel,
                                   List<F5Neighbour> neigh, F5Params p, List<String> act, Map<String, String> temporal) {
        return new F5Result(t.courseKey(), status, reason, smc, t.startMode(), funnel, neigh.size(), 0, 0, 0, act,
                List.of(), List.of(), neigh, temporal, describe(t));
    }

    /** Vecteur lisible : un tableau par bloc actif, une valeur par index CP (CP1 en premier). */
    static Map<String, List<Object>> describe(F5Race r) {
        Map<String, List<Object>> m = new LinkedHashMap<>();
        m.put("numPmu", Arrays.stream(r.nums()).boxed().map(x -> (Object) x).toList());
        for (Blk b : r.active()) {
            List<Object> l = new ArrayList<>();
            for (int i = 0; i < r.n(); i++) {
                if (b == Blk.F) {
                    l.add(r.ferrure()[i]);
                } else {
                    double v = r.num().get(b)[i];
                    l.add(Double.isNaN(v) ? null : round(v));
                }
            }
            m.put(b.name(), l);
        }
        List<Object> hs = new ArrayList<>();
        for (boolean x : r.horsStatIdx()) {
            hs.add(x);
        }
        m.put("horsStat", hs);
        return m;
    }

    public static F5Result predict(F5Race t, List<F5Hist> pool, F5Params p, F5Scales sc, Map<String, String> temporal) {
        return converge(t, rank(t, pool, p, sc, p.theta()), p, temporal);
    }

    static double round(double x) {
        return Math.round(x * 10000.0) / 10000.0;
    }

    private static String pct(double x) {
        return Math.round(x * 100) + " %";
    }
}
