-- Durable server-authored context; no credentials or perpetual consent snapshots.
create table public.ai_assessment_jobs (
    evaluation_id uuid primary key,
    attempt_id uuid not null references public.test_attempts(id) on delete cascade,
    owner_id uuid not null references public.student_profiles(user_id) on delete cascade,
    kind text not null check (kind in ('WRITING','SPEAKING')),
    feature text not null references public.ai_feature_access_policies(feature),
    force_system boolean not null default false,
    business_request_id uuid not null unique,
    created_at timestamptz not null default now()
);
create index ai_assessment_jobs_attempt_idx on public.ai_assessment_jobs(attempt_id,owner_id);
alter table public.ai_assessment_jobs enable row level security;
revoke all on public.ai_assessment_jobs from anon, authenticated;

-- Match existing evaluator budgets, without changing their prompts, rubric or output contract.
update public.ai_feature_access_policies set max_output_tokens=4000
where feature='WRITING_SELF' and max_output_tokens=2048 and revision=0;
update public.ai_feature_access_policies set max_output_tokens=3200
where feature='SPEAKING_SELF' and max_output_tokens=2048 and revision=0;
