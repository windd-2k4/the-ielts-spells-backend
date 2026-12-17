-- Additive AI access foundation. No finance/payment tables or existing AI routes changed.
create table public.ai_access_configuration (
    id integer primary key check (id=1),
    enabled boolean not null default false,
    daily_requests integer not null default 50 check (daily_requests between 1 and 10000),
    daily_tokens bigint not null default 100000 check (daily_tokens between 128 and 100000000),
    concurrent_requests integer not null default 2 check (concurrent_requests between 1 and 10),
    official_reserved_requests integer not null default 10 check (official_reserved_requests>=0 and official_reserved_requests<daily_requests),
    official_reserved_tokens bigint not null default 20000 check (official_reserved_tokens>=0 and official_reserved_tokens<daily_tokens),
    revision bigint not null default 0
);
insert into public.ai_access_configuration(id) values (1);

create table public.ai_access_provider_approvals (
    provider text primary key check (provider in ('GEMINI','NVIDIA','OPENAI','ANTHROPIC','OPENROUTER')),
    enabled boolean not null default false,
    minimum_age integer not null default 18 check (minimum_age between 18 and 100),
    models jsonb not null default '[]'::jsonb check (jsonb_typeof(models)='array'),
    terms_url text not null default '',
    data_policy text not null default '',
    reviewed_at timestamptz,
    reviewed_by uuid references public.profiles(id) on delete set null,
    revision bigint not null default 0
);
insert into public.ai_access_provider_approvals(provider) values ('GEMINI'),('NVIDIA'),('OPENAI'),('ANTHROPIC'),('OPENROUTER');

create table public.ai_feature_access_policies (
    feature text primary key,
    policy text not null check (policy in ('SYSTEM_ONLY','PERSONAL_ONLY','SYSTEM_PREFERRED','PERSONAL_PREFERRED')),
    enabled boolean not null default true,
    official boolean not null,
    daily_requests integer not null default 20 check (daily_requests between 1 and 10000),
    max_input_chars integer not null default 12000 check (max_input_chars between 1 and 100000),
    max_output_tokens integer not null default 2048 check (max_output_tokens between 1 and 32000),
    revision bigint not null default 0,
    check (not official or policy='SYSTEM_ONLY')
);
insert into public.ai_feature_access_policies(feature,policy,official) values
('CONNECTION_TEST','PERSONAL_ONLY',false),('TUTOR','SYSTEM_PREFERRED',false),('MISTAKE_EXPLANATION','SYSTEM_PREFERRED',false),
('MENTOR','SYSTEM_ONLY',false),('QUICK_SPEAKING','SYSTEM_ONLY',false),('WRITING_SELF','SYSTEM_ONLY',false),
('SPEAKING_SELF','SYSTEM_ONLY',false),('EXAMINER_SELF','SYSTEM_ONLY',false),('DICTIONARY_SELF','SYSTEM_ONLY',false),
('MANAGEMENT_IMPORT','SYSTEM_ONLY',true),('MATERIAL_GENERATION','SYSTEM_ONLY',true),
('ASSIGNMENT_EVALUATION','SYSTEM_ONLY',true),('OFFICIAL_PLACEMENT','SYSTEM_ONLY',true),('OPERATIONS','SYSTEM_ONLY',true);

create table public.ai_personal_connections (
    id uuid primary key,
    owner_id uuid not null references public.student_profiles(user_id) on delete cascade,
    provider text not null references public.ai_access_provider_approvals(provider),
    ciphertext text not null,
    encryption_key_id text not null,
    masked_key text not null,
    enabled boolean not null default true,
    state text not null default 'UNTESTED' check (state in ('UNTESTED','CONNECTED','INVALID_CREDENTIAL','DISABLED','ERROR')),
    checked_at timestamptz,
    last_used_at timestamptz,
    last_error text,
    revision bigint not null default 0,
    credential_version bigint not null default 1,
    unique(owner_id,provider)
);
create index ai_personal_owner_state_idx on public.ai_personal_connections(owner_id,state);

create table public.ai_user_preferences (
    owner_id uuid not null references public.student_profiles(user_id) on delete cascade,
    feature text not null references public.ai_feature_access_policies(feature),
    source text not null check (source in ('SYSTEM','PERSONAL')),
    provider text references public.ai_access_provider_approvals(provider),
    consent_version text,
    consent_at timestamptz,
    primary key(owner_id,feature),
    check (source='SYSTEM' or (provider is not null and consent_version is not null and consent_at is not null))
);

-- One locked owner row serializes reservations across instances without relying on in-memory limits.
create table public.ai_usage_owner_locks (
    owner_id uuid primary key references public.student_profiles(user_id) on delete cascade
);
create table public.ai_usage_requests (
    id uuid primary key,
    owner_id uuid not null references public.student_profiles(user_id) on delete cascade,
    feature text not null references public.ai_feature_access_policies(feature),
    client_request_id uuid not null,
    source text not null check (source in ('SYSTEM','PERSONAL')),
    status text not null check (status in ('RESERVED','COMPLETED','FAILED','EXPIRED')),
    reserved_tokens bigint not null check (reserved_tokens>=0),
    error_code text,
    created_at timestamptz not null default now(),
    expires_at timestamptz not null,
    completed_at timestamptz,
    unique(owner_id,feature,client_request_id)
);
create index ai_usage_owner_time_idx on public.ai_usage_requests(owner_id,created_at desc);
create index ai_usage_feature_time_idx on public.ai_usage_requests(feature,created_at desc);
create table public.ai_usage_attempts (
    id bigint generated always as identity primary key,
    request_id uuid not null references public.ai_usage_requests(id) on delete cascade,
    provider text not null,
    model text not null,
    source text not null check (source in ('SYSTEM','PERSONAL')),
    credential_id uuid,
    input_tokens bigint,
    output_tokens bigint,
    outcome text not null,
    latency_ms bigint not null,
    created_at timestamptz not null default now()
);
create index ai_usage_attempt_request_idx on public.ai_usage_attempts(request_id);
create index ai_usage_attempt_time_idx on public.ai_usage_attempts(created_at,provider,model,source);
create table public.ai_access_audit (
    id bigint generated always as identity primary key,
    actor_id uuid not null,
    action text not null,
    object_id text not null,
    created_at timestamptz not null default now()
);
-- New tables are backend-only; clear credentials never appear in audit or usage rows.
do $$ declare t text; begin
    foreach t in array array['ai_access_configuration','ai_access_provider_approvals','ai_feature_access_policies',
        'ai_personal_connections','ai_user_preferences','ai_usage_owner_locks','ai_usage_requests','ai_usage_attempts','ai_access_audit'] loop
        execute format('alter table public.%I enable row level security',t);
        execute format('revoke all on public.%I from anon, authenticated',t);
    end loop;
end $$;
