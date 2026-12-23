-- Alertes « tocard » : a T-20, l'analyse vectorielle place un cheval dans son Top 4 alors que sa cote depasse le seuil.
-- Table independante du pipeline Tracking (phases T15 / T5) : aucune FK, aucune modification des tables existantes.
-- origin : LIVE (alerte reelle) ou TEST (rejeu manuel).
-- hit = le cheval est dans les 4 premiers de l'arrivee officielle ; NULL tant que l'arrivee n'est pas connue.

CREATE TABLE IF NOT EXISTS vector_tocard_alert (
    id BIGSERIAL PRIMARY KEY,
    alert_key VARCHAR(255) NOT NULL UNIQUE,
    course_key VARCHAR(255) NOT NULL,
    race_date DATE NOT NULL,
    origin VARCHAR(10) NOT NULL DEFAULT 'LIVE',
    hippodrome VARCHAR(255),
    discipline VARCHAR(255),
    horse_number INTEGER NOT NULL,
    horse_name VARCHAR(255),
    odds DOUBLE PRECISION NOT NULL,
    vector_rank INTEGER NOT NULL,
    speed_rank INTEGER,
    prediction_rank INTEGER,
    votes INTEGER,
    nb_partants INTEGER,
    score DOUBLE PRECISION,
    p_top1 DOUBLE PRECISION,
    p_top3 DOUBLE PRECISION,
    p_top4 DOUBLE PRECISION,
    similar_races INTEGER,
    average_similarity DOUBLE PRECISION,
    minutes_before INTEGER,
    alert_at BIGINT,
    result_json TEXT,
    hit BOOLEAN,
    created_at TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_vector_tocard_date ON vector_tocard_alert (race_date);

-- Tables deja creees avant l ajout de ces colonnes
ALTER TABLE vector_tocard_alert ADD COLUMN IF NOT EXISTS speed_rank INTEGER;
ALTER TABLE vector_tocard_alert ADD COLUMN IF NOT EXISTS prediction_rank INTEGER;
ALTER TABLE vector_tocard_alert ADD COLUMN IF NOT EXISTS votes INTEGER;
ALTER TABLE vector_tocard_alert ADD COLUMN IF NOT EXISTS nb_partants INTEGER;
