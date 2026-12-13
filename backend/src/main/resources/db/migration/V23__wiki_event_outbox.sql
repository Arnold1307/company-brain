-- WS-25 T4: transaktionale Outbox für wiki.updated (sdlc-event/v1) an company-mcp.
-- Der Eintrag entsteht in der Transaktion des Wiki-Schreibvorgangs; ein Relay sendet danach.
-- event_id steht beim Einreihen fest und wird bei jedem Versuch unverändert mitgeschickt.
CREATE TABLE wiki_event_outbox (
    event_id        UUID PRIMARY KEY,
    event_type      TEXT NOT NULL,
    body            JSONB NOT NULL,
    status          TEXT NOT NULL CHECK (status IN ('PENDING', 'SENDING', 'DELIVERED', 'REJECTED', 'FAILED')),
    attempts        INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_error      TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX wiki_event_outbox_due_idx ON wiki_event_outbox (status, next_attempt_at);
