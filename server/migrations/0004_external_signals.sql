-- Keep licensed or officially authorized external signals separate from community votes.
-- External records never contribute to the 3-report / 60% community consensus threshold.
CREATE TABLE external_signals (
    phone_e164 TEXT NOT NULL,
    source_id TEXT NOT NULL,
    source_name TEXT NOT NULL,
    source_url TEXT NOT NULL,
    reuse_basis TEXT NOT NULL,
    signal_type TEXT NOT NULL CHECK (signal_type IN ('reported_spam', 'do_not_call', 'official_warning')),
    category TEXT NOT NULL CHECK (category IN ('SCAM', 'IMPERSONATION', 'TELEMARKETING', 'ROBOCALL', 'DEBT_COLLECTION', 'SURVEY', 'SILENT_CALL', 'HARASSMENT', 'OTHER')),
    first_seen_at TEXT NOT NULL,
    last_seen_at TEXT NOT NULL,
    PRIMARY KEY (phone_e164, source_id, category)
);
CREATE INDEX idx_external_signals_phone ON external_signals(phone_e164);
CREATE INDEX idx_external_signals_source ON external_signals(source_id);
