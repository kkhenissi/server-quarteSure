package com.fdc.quartesure.quartesurebackend.vector;

import com.fdc.quartesure.quartesurebackend.vector.VectorModels.*;

import java.util.*;

/**
 * Recherche des courses historiques dont la configuration (convergence et ecarts) ressemble a celle
 * de la course analysee, puis lecture de leur arrivee case par case.
 *
 * Moteur pur : le corpus est fourni par l'appelant, deja restreint aux courses anterieures a la course
 * analysee (aucune fuite temporelle possible ici). L'arrivee ne sert JAMAIS a la similarite.
 */
public final class VectorEngine {

    /** Nombre de courses voisines retenues. */
    public static final int NEIGHBOURS = 100;
    /** Largeur du noyau : similarite = exp(-d^2 / BANDWIDTH), d^2 = ecart quadratique moyen pondere (0 a ~0,2). */
    static final double BANDWIDTH = 0.08;
    /** En dessous de cette part du poids total en commun (donnees manquantes), deux courses ne sont pas comparables. */
    static final double MIN_COMMON = 0.5;
    /** Poids du prior (voisins fictifs a la frequence theorique) : evite les scores extremes sur peu de donnees. */
    static final double PRIOR_WEIGHT = 5;

    /** Poids quadratique de chaque dimension : part de sa famille / 12, plus le nombre de partants (somme = 1). */
    static final double[] W2 = buildWeights();

    private VectorEngine() {
    }

    private static double[] buildWeights() {
        double total = 0;
        for (double s : VectorFeatureExtractor.BLOCK_SHARE) {
            total += s;
        }
        double[] w = new double[VectorFeatureExtractor.DIM];
        for (int b = 0; b < VectorFeatureExtractor.BLOCKS; b++) {
            for (int s = 0; s < VectorFeatureExtractor.SLOTS; s++) {
                w[VectorFeatureExtractor.idx(b, s)] =
                        (1 - VectorFeatureExtractor.SIZE_SHARE) * VectorFeatureExtractor.BLOCK_SHARE[b] / total / VectorFeatureExtractor.SLOTS;
            }
        }
        w[VectorFeatureExtractor.SIZE_IDX] = VectorFeatureExtractor.SIZE_SHARE;
        return w;
    }

    /**
     * Similarite 0..1 entre deux vecteurs de course. Les dimensions manquantes dans l'un des deux
     * sont ignorees et le poids restant est remis a l'echelle.
     */
    static double similarity(double[] a, double[] b) {
        double sum = 0, common = 0;
        for (int i = 0; i < a.length; i++) {
            if (Double.isNaN(a[i]) || Double.isNaN(b[i])) {
                continue;
            }
            double d = a[i] - b[i];
            sum += W2[i] * d * d;
            common += W2[i];
        }
        if (common < MIN_COMMON) {
            return 0;
        }
        return Math.exp(-(sum / common) / BANDWIDTH);
    }

    private record Scored(HistoricalRace race, double sim) {
    }

    public static PredictionResult predict(RaceVector target, List<HistoricalRace> corpus) {
        return predict(target, corpus, NEIGHBOURS);
    }

    public static PredictionResult predict(RaceVector target, List<HistoricalRace> corpus, int neighbours) {
        if (neighbours < 1 || neighbours > NEIGHBOURS) throw new IllegalArgumentException("Invalid neighbours count");
        List<Scored> scored = new ArrayList<>();
        for (HistoricalRace h : corpus) {
            if (h.race().family() != target.family()
                    || h.race().courseKey().equals(target.courseKey())
                    || h.finish().isEmpty()) {
                continue;
            }
            double s = similarity(target.vector(), h.race().vector());
            if (s > 0) {
                scored.add(new Scored(h, s));
            }
        }
        scored.sort((x, y) -> Double.compare(y.sim(), x.sim()));
        List<Scored> nb = scored.subList(0, Math.min(neighbours, scored.size()));

        if (nb.isEmpty()) {
            // Aucun voisin : le classement ne serait que le prior theorique (identique pour toutes les courses)
            return new PredictionResult(target.courseKey(), false,
                    "aucune course similaire en memoire (lancer le batch de rejeu)", 0, 0, List.of(), List.of());
        }
        double avgSim = nb.stream().mapToDouble(Scored::sim).average().orElse(0);
        List<SimilarRace> top = new ArrayList<>();
        for (int i = 0; i < Math.min(10, nb.size()); i++) {
            Scored s = nb.get(i);
            top.add(new SimilarRace(s.race().race().courseKey(), s.race().race().raceDate(), round(s.sim()),
                    top4Slots(s.race()).stream().map(x -> x + 1).toList()));
        }

        // Votes : pour chaque course similaire, les cases (rangs Cheval Perf) des 4 premiers de son arrivee
        int[] votes = new int[VectorFeatureExtractor.SLOTS];
        double[] weighted = new double[VectorFeatureExtractor.SLOTS];
        for (Scored s : nb) {
            for (int slot : top4Slots(s.race())) {
                votes[slot]++;
                weighted[slot] += s.sim();
            }
        }

        double n = target.nbPartants();
        List<HorsePrediction> ranking = new ArrayList<>();
        for (int slot = 0; slot < VectorFeatureExtractor.SLOTS; slot++) {
            if (target.slotNums()[slot] < 0) {
                continue; // case vide (moins de 12 partants)
            }
            double sw = 0, s1 = 0, s3 = 0, s4 = 0;
            for (Scored s : nb) {
                Integer place = s.race().finish().get(s.race().race().slotNums()[slot]);
                sw += s.sim();
                if (place != null) {
                    s1 += place <= 1 ? s.sim() : 0;
                    s3 += place <= 3 ? s.sim() : 0;
                    s4 += place <= 4 ? s.sim() : 0;
                }
            }
            // lissage vers la frequence theorique d'une course de n partants
            double wt = sw + PRIOR_WEIGHT;
            double p1 = (s1 + PRIOR_WEIGHT * 1 / n) / wt;
            double p3 = (s3 + PRIOR_WEIGHT * 3 / n) / wt;
            double p4 = (s4 + PRIOR_WEIGHT * 4 / n) / wt;
            double score = 100 * (0.25 * p1 + 0.35 * p3 + 0.40 * p4);
            ranking.add(new HorsePrediction(target.slotNums()[slot], slot + 1,
                    round(score), round(p1), round(p3), round(p4), votes[slot], round(weighted[slot])));
        }
        // Classement : cases les plus souvent dans les 4 premiers des courses similaires (puis votes ponderes, puis score)
        ranking.sort(Comparator.comparingInt(HorsePrediction::votes).reversed()
                .thenComparing(Comparator.comparingDouble(HorsePrediction::weightedVotes).reversed())
                .thenComparing(Comparator.comparingDouble(HorsePrediction::score).reversed())
                .thenComparingInt(HorsePrediction::slot));

        return new PredictionResult(target.courseKey(), true, null, nb.size(), round(avgSim), ranking, top);
    }

    /** Cases (0-based, ordre Cheval Perf) des chevaux classes 1 a 4 a l arrivee ; un cheval hors Top 12 est ignore. */
    static List<Integer> top4Slots(HistoricalRace h) {
        List<Map.Entry<Integer, Integer>> placed = new ArrayList<>();
        for (Map.Entry<Integer, Integer> e : h.finish().entrySet()) {
            if (e.getValue() <= 4) {
                placed.add(e);
            }
        }
        placed.sort(Map.Entry.comparingByValue());
        int[] nums = h.race().slotNums();
        List<Integer> slots = new ArrayList<>();
        for (Map.Entry<Integer, Integer> e : placed) {
            for (int s = 0; s < nums.length; s++) {
                if (nums[s] == e.getKey()) {
                    slots.add(s);
                    break;
                }
            }
        }
        return slots;
    }

    private static double round(double x) {
        return Math.round(x * 1000.0) / 1000.0;
    }
}
