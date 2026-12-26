package com.fdc.quartesure.quartesurebackend.vector;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.List;

/** Requetes de l'API F5 (les contrats F4 ne changent pas). */
public final class VectorF5Dto {

    private VectorF5Dto() {
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RawHorse {
        private Integer numPmu;
        private String deferre;
        private Double handicapDistance;
    }

    /** Complements de course issus du programme : distance officielle, mode de depart (null = inconnu, jamais deduit). */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ExtraDto {
        private Double distance;
        private String startMode;
        private String startModeSource;
        private List<RawHorse> horses;
    }

    /** Course a analyser : le front envoie le vectorInput F4 deja calcule + les complements bruts. */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LiveRequest {
        private String courseKey;
        private LocalDate raceDate;
        private String discipline;
        private JsonNode vectorInput;
        private ExtraDto extra;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EnrichItem {
        private String courseKey;
        private Double distance;
        private String startMode;
        private String startModeSource;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EnrichRequest {
        private List<EnrichItem> items;
        /** true : reecrit les lignes F5 existantes (sinon elles sont laissees telles quelles). */
        private boolean refresh;
    }
}
