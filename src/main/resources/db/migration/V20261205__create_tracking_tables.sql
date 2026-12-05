-- Persistance globale du Tracking SafeTurf.
-- Aucune dépendance avec les utilisateurs.

CREATE TABLE IF NOT EXISTS tracking_analysis (
    id BIGSERIAL PRIMARY KEY,
    course_key VARCHAR(255) NOT NULL,
    race_date DATE NOT NULL,
    hippodrome VARCHAR(255),
    reunion VARCHAR(255),
    course VARCHAR(255),
    discipline VARCHAR(255),
    distance INTEGER,
    depart_ms BIGINT NOT NULL,
    phase VARCHAR(10) NOT NULL,
    analysed_at TIMESTAMP NOT NULL,
    config_version VARCHAR(255) NOT NULL,
    analysis_json TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL,

    CONSTRAINT uk_tracking_analysis_course_phase_config
        UNIQUE (course_key, phase, config_version)
);

CREATE INDEX IF NOT EXISTS idx_tracking_analysis_date
    ON tracking_analysis (race_date);


CREATE TABLE IF NOT EXISTS tracking_alert (
    id BIGSERIAL PRIMARY KEY,
    alert_key VARCHAR(255) NOT NULL,
    analysis_id BIGINT NOT NULL,
    alert_type VARCHAR(30) NOT NULL,
    horse_number INTEGER,
    minutes_before_start INTEGER NOT NULL,
    alert_at TIMESTAMP NOT NULL,
    alert_json TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL,

    CONSTRAINT uk_tracking_alert_key
        UNIQUE (alert_key),

    CONSTRAINT fk_tracking_alert_analysis
        FOREIGN KEY (analysis_id)
        REFERENCES tracking_analysis (id)
);

CREATE INDEX IF NOT EXISTS idx_tracking_alert_analysis
    ON tracking_alert (analysis_id);

CREATE INDEX IF NOT EXISTS idx_tracking_alert_type
    ON tracking_alert (alert_type);


CREATE TABLE IF NOT EXISTS tracking_race_result (
    course_key VARCHAR(255) PRIMARY KEY,
    race_date DATE NOT NULL,
    arrival_json TEXT,
    reports_json TEXT,
    result_status VARCHAR(30) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_tracking_result_date
    ON tracking_race_result (race_date);

CREATE INDEX IF NOT EXISTS idx_tracking_result_status
    ON tracking_race_result (result_status);