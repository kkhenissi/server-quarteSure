-- SafeTurf Vector Intelligence F2 : memoire historique vectorisee (une ligne = une course).
-- v1 sans pgvector : le vecteur (61 dimensions utiles dont le nombre de partants, NaN = manquant) est stocke en texte et compare en Java.
-- Migration ulterieure possible vers pgvector (apres avoir traite les NaN).
--
-- Separation stricte avant/apres course :
--   race_vector, input_json = donnees connues AVANT la course (jamais l'arrivee)
--   finish_json             = arrivee officielle (numPmu -> place), utilisee uniquement comme etiquette
--
-- source : TRACKING (analyses du Tracking Engine) ou HISTORICAL (batch de rejeu de l'historique).
-- analysis_id n'est renseigne que pour TRACKING.

CREATE TABLE IF NOT EXISTS vector_race_profile (
    id BIGSERIAL PRIMARY KEY,
    source VARCHAR(20) NOT NULL,
    analysis_id BIGINT,
    course_key VARCHAR(255) NOT NULL,
    race_date DATE NOT NULL,
    phase VARCHAR(10) NOT NULL,
    feature_version VARCHAR(50) NOT NULL,
    discipline VARCHAR(255),
    nb_partants INTEGER NOT NULL,
    race_vector TEXT NOT NULL,
    input_json TEXT NOT NULL,
    finish_json TEXT,
    created_at TIMESTAMP NOT NULL,

    CONSTRAINT uk_vector_race_course_phase_version
        UNIQUE (course_key, phase, feature_version)
);

CREATE INDEX IF NOT EXISTS idx_vector_race_date
    ON vector_race_profile (race_date);

CREATE INDEX IF NOT EXISTS idx_vector_race_phase_version
    ON vector_race_profile (phase, feature_version);
