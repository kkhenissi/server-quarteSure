package com.fdc.quartesure.quartesurebackend.vector;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/** Une course historique envoyee par le batch de rejeu (meme format vectorInput que le Tracking Engine). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class VectorIngestRequest {

    private String courseKey;
    private LocalDate raceDate;
    private String discipline;
    /** Bloc vectorInput F2 calcule avec les seules performances anterieures a la course. */
    private JsonNode vectorInput;
    /** Arrivee officielle : [[3],[7],[1,5],...] (groupes = ex aequo). */
    private JsonNode arrival;
}
