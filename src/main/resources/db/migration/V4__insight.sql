ALTER TABLE turns
    ADD COLUMN IF NOT EXISTS retrieval_ms INT,
    ADD COLUMN IF NOT EXISTS first_token_ms INT,
    ADD COLUMN IF NOT EXISTS tokens_in INT,
    ADD COLUMN IF NOT EXISTS tokens_out INT,
    ADD COLUMN IF NOT EXISTS rag_hit BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS rag_chunk_ids TEXT,
    ADD COLUMN IF NOT EXISTS intent VARCHAR(32),
    ADD COLUMN IF NOT EXISTS slots_json TEXT,
    ADD COLUMN IF NOT EXISTS stage VARCHAR(32),
    ADD COLUMN IF NOT EXISTS degraded BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS degrade_reason VARCHAR(48),
    ADD COLUMN IF NOT EXISTS trace_id VARCHAR(64);
CREATE INDEX IF NOT EXISTS idx_turns_trace ON turns (trace_id);

CREATE TABLE IF NOT EXISTS call_insight (
    call_id VARCHAR(64) PRIMARY KEY,
    tenant_id BIGINT NOT NULL DEFAULT 1 REFERENCES tenant(id),
    summary TEXT,
    intent_tags VARCHAR(256),
    sentiment_tag VARCHAR(32),
    lead_grade VARCHAR(16),
    goal_achieved BOOLEAN NOT NULL DEFAULT FALSE,
    qa_advice TEXT,
    trace_id VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_call_insight_tenant_created ON call_insight (tenant_id, created_at);
