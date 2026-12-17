create table public.ai_conversations (
    id uuid primary key,
    owner_id uuid not null references public.student_profiles(user_id) on delete cascade,
    title varchar(120) not null,
    archived boolean not null default false,
    revision bigint not null default 0,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);
create index ai_conversations_owner_updated_idx on public.ai_conversations(owner_id,archived,updated_at desc,id);
create table public.ai_messages (
    id uuid primary key,
    conversation_id uuid not null references public.ai_conversations(id) on delete cascade,
    position bigint generated always as identity,
    role text not null check (role in ('user','assistant')),
    content text not null default '',
    feedback text check (feedback in ('HELPFUL','NOT_HELPFUL')),
    created_at timestamptz not null default now(),
    unique(conversation_id,position)
);
create table public.ai_generations (
    id uuid primary key references public.ai_messages(id) on delete cascade,
    conversation_id uuid not null references public.ai_conversations(id) on delete cascade,
    owner_id uuid not null references public.student_profiles(user_id) on delete cascade,
    user_message_id uuid not null references public.ai_messages(id) on delete cascade,
    client_request_id uuid not null,
    request_hash text not null,
    parent_generation_id uuid references public.ai_generations(id) on delete set null,
    status text not null check (status in ('PENDING','STREAMING','COMPLETED','CANCELLED','FAILED','INTERRUPTED')),
    source text check (source in ('SYSTEM','PERSONAL')),
    provider text,
    model text,
    usage_request_id uuid references public.ai_usage_requests(id) on delete set null,
    input_tokens bigint,
    output_tokens bigint,
    context_truncated boolean not null default false,
    error_code text,
    event_sequence bigint not null default 0,
    created_at timestamptz not null default now(),
    finished_at timestamptz,
    unique(owner_id,client_request_id)
);
create unique index ai_generation_one_active_idx on public.ai_generations(conversation_id) where status in ('PENDING','STREAMING');
create index ai_generation_stale_idx on public.ai_generations(status,created_at);
create table public.ai_generation_events (
    generation_id uuid not null references public.ai_generations(id) on delete cascade,
    sequence bigint not null,
    type text not null check (type in ('started','delta','usage','completed','cancelled','failed','interrupted')),
    payload jsonb not null,
    created_at timestamptz not null default now(),
    primary key(generation_id,sequence)
);
do $$ declare t text; begin
    foreach t in array array['ai_conversations','ai_messages','ai_generations','ai_generation_events'] loop
        execute format('alter table public.%I enable row level security',t);
        execute format('revoke all on public.%I from anon,authenticated',t);
    end loop;
end $$;
