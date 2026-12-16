-- SafeTurf Vector Intelligence : memoire historique vectorisee.
-- v1 sans pgvector : les vecteurs sont stockes en texte (CSV) et compares en Java.
-- Migration ulterieure possible vers pgvector :
--   ALTER COLUMN race_vector TYPE vector(n) USING ('[' || race_vector || ']')::vector
--
-- Separation stricte avant/apres course :
--   race_vector, horses_json = donnees connues AVANT la course (jamais l'arrivee)
--   finish_json              = resultat officiel, utilise uniquement comme etiquette

CREATE TABLE IF NOT EXISTS vector_race_profile (
    id BIGSERIAL PRIMARY KEY,
    analysis_id BIGINT NOT NULL,
    course_key VARCHAR(255) NOT NULL,
    race_date DATE NOT NULL,
    phase VARCHAR(10) NOT NULL,
    feature_version VARCHAR(50) NOT NULL,
    discipline VARCHAR(255),
    distance INTEGER,
    nb_partants INTEGER NOT NULL,
    race_vector TEXT NOT NULL,
    horses_json TEXT NOT NULL,
    finish_json TEXT,
    created_at TIMESTAMP NOT NULL,

    CONSTRAINT uk_vector_race_analysis_version
        UNIQUE (analysis_id, feature_version),

    CONSTRAINT fk_vector_race_analysis
        FOREIGN KEY (analysis_id)
        REFERENCES tracking_analysis (id)
);

CREATE INDEX IF NOT EXISTS idx_vector_race_date
    ON vector_race_profile (race_date);

CREATE INDEX IF NOT EXISTS idx_vector_race_phase_version
    ON vector_race_profile (phase, feature_version);
