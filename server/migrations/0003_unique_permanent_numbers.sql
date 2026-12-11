-- Collapse historical submissions into one permanent row per phone number.
-- Preserve the total and per-category counts before removing per-submission rows.
CREATE TABLE community_numbers (
    phone_e164 TEXT PRIMARY KEY NOT NULL,
    total_reports INTEGER NOT NULL CHECK (total_reports > 0),
    scam_count INTEGER NOT NULL DEFAULT 0 CHECK (scam_count >= 0),
    impersonation_count INTEGER NOT NULL DEFAULT 0 CHECK (impersonation_count >= 0),
    telemarketing_count INTEGER NOT NULL DEFAULT 0 CHECK (telemarketing_count >= 0),
    robocall_count INTEGER NOT NULL DEFAULT 0 CHECK (robocall_count >= 0),
    debt_collection_count INTEGER NOT NULL DEFAULT 0 CHECK (debt_collection_count >= 0),
    survey_count INTEGER NOT NULL DEFAULT 0 CHECK (survey_count >= 0),
    silent_call_count INTEGER NOT NULL DEFAULT 0 CHECK (silent_call_count >= 0),
    harassment_count INTEGER NOT NULL DEFAULT 0 CHECK (harassment_count >= 0),
    other_count INTEGER NOT NULL DEFAULT 0 CHECK (other_count >= 0),
    first_reported_at TEXT NOT NULL,
    last_reported_at TEXT NOT NULL,
    CHECK (total_reports = scam_count + impersonation_count + telemarketing_count +
      robocall_count + debt_collection_count + survey_count + silent_call_count +
      harassment_count + other_count)
);

INSERT INTO community_numbers (
    phone_e164, total_reports, scam_count, impersonation_count, telemarketing_count,
    robocall_count, debt_collection_count, survey_count, silent_call_count,
    harassment_count, other_count, first_reported_at, last_reported_at
)
SELECT
    phone_e164,
    COUNT(*),
    SUM(CASE WHEN category = 'SCAM' THEN 1 ELSE 0 END),
    SUM(CASE WHEN category = 'IMPERSONATION' THEN 1 ELSE 0 END),
    SUM(CASE WHEN category = 'TELEMARKETING' THEN 1 ELSE 0 END),
    SUM(CASE WHEN category = 'ROBOCALL' THEN 1 ELSE 0 END),
    SUM(CASE WHEN category = 'DEBT_COLLECTION' THEN 1 ELSE 0 END),
    SUM(CASE WHEN category = 'SURVEY' THEN 1 ELSE 0 END),
    SUM(CASE WHEN category = 'SILENT_CALL' THEN 1 ELSE 0 END),
    SUM(CASE WHEN category = 'HARASSMENT' THEN 1 ELSE 0 END),
    SUM(CASE WHEN category = 'OTHER' THEN 1 ELSE 0 END),
    MIN(created_at),
    MAX(created_at)
FROM spam_reports
GROUP BY phone_e164;

DROP TABLE spam_reports;
