CREATE TABLE IF NOT EXISTS spam_reports (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    phone_e164 TEXT NOT NULL,
    category TEXT NOT NULL CHECK (category IN ('SCAM', 'TELEMARKETING', 'ROBOCALL', 'OTHER')),
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
);

CREATE INDEX IF NOT EXISTS idx_spam_reports_phone_created
    ON spam_reports (phone_e164, created_at);

CREATE INDEX IF NOT EXISTS idx_spam_reports_phone_category
    ON spam_reports (phone_e164, category);

CREATE INDEX IF NOT EXISTS idx_spam_reports_created
    ON spam_reports (created_at);
