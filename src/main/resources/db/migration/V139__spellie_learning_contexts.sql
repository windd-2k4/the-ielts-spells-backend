-- Additive learning references; no duplicated passages, transcripts, submissions or financial changes.
alter table ai_conversations add column context_reference jsonb;
create table ai_generation_contexts (
    generation_id uuid primary key references ai_generations(id) on delete cascade,
    reference jsonb not null,
    source_digest varchar(64) not null,
    consent_version varchar(64),
    consent_provider varchar(32),
    blocks jsonb not null default '[]'::jsonb,
    created_at timestamptz not null default now()
);
create index ai_generation_context_reference on ai_generation_contexts using gin(reference);
alter table ai_generation_contexts enable row level security;
revoke all on ai_generation_contexts from anon, authenticated;
