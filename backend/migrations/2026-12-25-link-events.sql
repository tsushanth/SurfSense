-- Linking funnel, append-only (backend/linkEvents.js). Applied to production 2026-12-25 before backend v12.
-- Event name, device type and a robot flag only: no client id, code, device name or IP.
CREATE TABLE IF NOT EXISTS public.link_events (
    id bigserial PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    event text NOT NULL CHECK (event IN ('code_created', 'code_rejected', 'linked', 'relinked', 'unlinked')),
    client_type text NOT NULL,
    robot boolean NOT NULL DEFAULT false,
    reason text
);
CREATE INDEX IF NOT EXISTS link_events_created_at_idx ON public.link_events (created_at);
-- Service role only, like the other tables (no policies = anon/authenticated get nothing).
ALTER TABLE public.link_events ENABLE ROW LEVEL SECURITY;
-- Rollback: DROP TABLE public.link_events;  (backend v12 keeps answering: writes are best-effort)
