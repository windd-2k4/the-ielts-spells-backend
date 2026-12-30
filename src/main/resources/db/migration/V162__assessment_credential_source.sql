-- Bind a queued evaluation to the quota decision. Only the provider name is stored.
alter table public.ai_assessment_jobs
    add column credential_source text not null default 'SYSTEM';
