create table public.ai_settings_revision (
    id integer primary key check (id = 1),
    revision bigint not null default 0
);
insert into public.ai_settings_revision(id) values (1);
create table public.ai_provider_settings (
    provider text primary key check (provider in ('GEMINI','NVIDIA')),
    enabled boolean not null,
    encrypted_key text
);
create table public.ai_task_routes (
    task text not null,
    position integer not null check (position between 0 and 7),
    provider text not null check (provider in ('GEMINI','NVIDIA')),
    model text not null check (length(model) between 1 and 160),
    primary key(task, position),
    unique(task, provider, model),
    check (task in ('IMPORT','CHAT','QUIZ','WRITING','SPEAKING','DICTIONARY','SPEAKING_FOLLOW_UP'))
);
create table public.ai_settings_history (
    id bigint generated always as identity primary key,
    revision bigint not null unique,
    actor_id uuid not null,
    changes jsonb not null,
    created_at timestamptz not null default now()
);
alter table public.ai_settings_revision enable row level security;
alter table public.ai_provider_settings enable row level security;
alter table public.ai_task_routes enable row level security;
alter table public.ai_settings_history enable row level security;
revoke all on public.ai_settings_revision, public.ai_provider_settings, public.ai_task_routes, public.ai_settings_history from anon, authenticated;
