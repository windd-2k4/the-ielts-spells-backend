create table public.student_access_plans (
    student_id uuid primary key references public.student_profiles(user_id) on delete cascade,
    plan text not null check (plan in ('BASIC','PRO')),
    weekly_limit integer not null default 7 check (weekly_limit between 0 and 1000),
    revision bigint not null default 0,
    updated_by uuid,
    updated_at timestamptz not null default now()
);
create table public.student_ai_weekly_usage (
    student_id uuid not null references public.student_profiles(user_id) on delete cascade,
    feature text not null check (feature in ('SPEAKING_EXAMINER','SPEAKING_EVALUATION','WRITING_EVALUATION')),
    resource_id uuid not null,
    used_at timestamptz not null default now(),
    primary key(student_id,feature,resource_id)
);
create index student_ai_weekly_usage_window_idx on public.student_ai_weekly_usage(student_id,used_at,feature);
create table public.student_access_plan_history (
    id bigint generated always as identity primary key,
    student_id uuid not null references public.student_profiles(user_id) on delete cascade,
    actor_id uuid not null,
    previous_plan text not null,
    plan text not null,
    previous_weekly_limit integer not null,
    weekly_limit integer not null,
    changed_at timestamptz not null default now()
);
alter table public.student_access_plans enable row level security;
alter table public.student_ai_weekly_usage enable row level security;
alter table public.student_access_plan_history enable row level security;
revoke all on public.student_access_plans,public.student_ai_weekly_usage,public.student_access_plan_history from anon,authenticated;
