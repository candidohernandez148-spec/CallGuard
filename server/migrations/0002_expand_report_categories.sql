-- Expand community report categories without losing historical reports.
-- Existing category codes remain valid; new codes are available for future reports.
CREATE TABLE spam_reports_new (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    phone_e164 TEXT NOT NULL,
    category TEXT NOT NULL CHECK (category IN (
        'SCAM',
        'IMPERSONATION',
        'TELEMARKETING',
        'ROBOCALL',
        'DEBT_COLLECTION',
        'SURVEY',
        'SILENT_CALL',
        'HARASSMENT',
        'OTHER'
    )),
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
);

INSERT INTO spam_reports_new (id, phone_e164, category, created_at)
SELECT id, phone_e164, category, created_at FROM spam_reports;

DROP TABLE spam_reports;
ALTER TABLE spam_reports_new RENAME TO spam_reports;

CREATE INDEX IF NOT EXISTS idx_spam_reports_phone_created
    ON spam_reports (phone_e164, created_at);

CREATE INDEX IF NOT EXISTS idx_spam_reports_phone_category
    ON spam_reports (phone_e164, category);

CREATE INDEX IF NOT EXISTS idx_spam_reports_created
    ON spam_reports (created_at);
