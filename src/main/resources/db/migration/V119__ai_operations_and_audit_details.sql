create table public.ai_operating_policy (
    id integer primary key check (id = 1),
    request_timeout_seconds integer check (request_timeout_seconds between 1 and 600),
    total_budget_seconds integer not null check (total_budget_seconds between 1 and 3600),
    max_retries integer not null check (max_retries between 0 and 3),
    initial_backoff_ms integer not null check (initial_backoff_ms between 0 and 30000),
    max_backoff_ms integer not null check (max_backoff_ms between initial_backoff_ms and 60000),
    fallback_transient boolean not null,
    fallback_unavailable boolean not null,
    fallback_auth boolean not null,
    fallback_invalid_response boolean not null
);
-- No policy row: inherit existing server settings until the first explicit save.
alter table public.ai_provider_settings add column updated_at timestamptz;
alter table public.ai_provider_settings add column updated_by uuid;
alter table public.ai_provider_settings add column key_version bigint not null default 0;
alter table public.ai_provider_settings add column last_auth jsonb;
alter table public.ai_provider_settings add column last_inference jsonb;
alter table public.ai_settings_history add column details jsonb not null default '[]'::jsonb
    check (jsonb_typeof(details) = 'array');
create index ai_settings_history_created_at_idx on public.ai_settings_history(created_at desc);
create index ai_settings_history_actor_idx on public.ai_settings_history(actor_id,created_at desc);
create table public.ai_admin_probe_limits (
    actor_id uuid primary key,
    window_start timestamptz not null default now(),
    request_count integer not null default 1
);
alter table public.ai_operating_policy enable row level security;
alter table public.ai_admin_probe_limits enable row level security;
revoke all on public.ai_operating_policy, public.ai_admin_probe_limits from anon,authenticated;
