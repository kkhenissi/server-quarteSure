package com.fdc.quartesure.quartesurebackend.vector;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/** Alerte tocard envoyee par le Tracking (a l'emission, puis de nouveau quand l'arrivee est connue). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class VectorTocardRequest {

    private String courseKey;
    /** LIVE (alerte reelle a T-20) ou TEST (rejeu manuel sans fenetre de temps) ; LIVE par defaut. */
    private String origin;
    private LocalDate raceDate;
    private String hippodrome;
    private String discipline;
    private Integer horseNumber;
    private String horseName;
    private Double odds;
    private Integer vectorRank;
    /** Rang Speed Order (>=), rang SafeTurf Prediction (>=), votes vectoriels et taille du lot : pour analyser les filtres. */
    private Integer speedRank;
    private Integer predictionRank;
    private Integer jockeyRank;
    private Double jockeyZ;
    private Integer votes;
    private Integer nbPartants;
    private Double score;
    private Double probTop1;
    private Double probTop3;
    private Double probTop4;
    private Integer similarRaces;
    private Double averageSimilarity;
    private Integer minutesBefore;
    private Long alertAt;
    /** Arrivee officielle [[3],[7],...] ; absente a l'emission de l'alerte. */
    private JsonNode arrival;
}
