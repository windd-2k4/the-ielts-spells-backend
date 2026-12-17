create table public.adaptive_recommendation_policies (
 version text primary key, parameters jsonb not null, created_at timestamptz not null default now()
);
insert into public.adaptive_recommendation_policies(version,parameters) values
('priority-v1','{"defaultImpact":1.0,"typeImpacts":{},"provisionalPriority":0.25,"reviewMaximum":0.25,"reviewAfterDays":14,"source":"Engineering starting assumptions; equal impact without empirical band-impact data; not measured coefficients"}');
create trigger immutable_recommendation_policy before update or delete on public.adaptive_recommendation_policies
 for each row execute function public.guard_mastery_policy_version();
alter table public.adaptive_recommendation_policies enable row level security;
revoke all on public.adaptive_recommendation_policies from public,anon,authenticated;

alter table public.adaptive_recommendations
 add column reason_details jsonb,
 add column recommendation_policy_version text references public.adaptive_recommendation_policies(version),
 add column practice_plan jsonb;
-- Keep the newest legacy ACTIVE row and retain the others in history before enforcing uniqueness.
with ranked as (select id,row_number() over(partition by learner_id order by created_at desc,id) n
 from public.adaptive_recommendations where status='ACTIVE')
update public.adaptive_recommendations r set status='SUPERSEDED',updated_at=now()
from ranked where r.id=ranked.id and ranked.n>1;
create unique index uq_adaptive_active_learner on public.adaptive_recommendations(learner_id) where status='ACTIVE';

create table public.adaptive_recommendation_runs (
 learner_id uuid primary key, status text not null check(status in ('READY','NO_EVIDENCE','NO_CONTENT','NO_PRIORITY','LOCKED','DISABLED')),
 policy_version text not null references public.adaptive_recommendation_policies(version),
 skipped jsonb not null default '[]', evaluated_at timestamptz not null default now()
);
create table public.adaptive_recommendation_overrides (
 id uuid primary key, learner_id uuid not null, component_code text not null references public.adaptive_knowledge_components(code),
 recommendation_id uuid not null references public.adaptive_recommendations(id), course_id uuid not null references public.courses(id),
 created_by uuid not null, reason text not null check(length(trim(reason)) between 1 and 1000),
 created_at timestamptz not null default now(), locked_until timestamptz not null,
 cancelled_at timestamptz, cancelled_by uuid, cancellation_reason text,
 check(locked_until>created_at),
 check((cancelled_at is null and cancelled_by is null and cancellation_reason is null) or
 (cancelled_at is not null and cancelled_by is not null and length(trim(cancellation_reason)) between 1 and 1000))
);
create index ix_adaptive_override_lock on public.adaptive_recommendation_overrides(learner_id,locked_until) where cancelled_at is null;
alter table public.test_attempts add column adaptive_recommendation_id uuid unique references public.adaptive_recommendations(id);
drop index public.uq_test_attempts_active_self_practice;
create unique index uq_test_attempts_active_self_practice on public.test_attempts(student_id,test_version_id)
 where attempt_origin='SELF_PRACTICE' and status='IN_PROGRESS' and adaptive_recommendation_id is null;
create table public.test_attempt_question_selections (
 attempt_id uuid not null references public.test_attempts(id), question_key text not null,
 primary key(attempt_id,question_key)
);
alter table public.adaptive_recommendation_overrides enable row level security;
alter table public.adaptive_recommendation_runs enable row level security;
alter table public.test_attempt_question_selections enable row level security;
revoke all on public.adaptive_recommendation_overrides,public.adaptive_recommendation_runs,public.test_attempt_question_selections from public,anon,authenticated;
-- Rollback: retain additive schema AND selection-aware delivery for all micro history.
-- Completing in-progress attempts is insufficient: old delivery also misreads completed micro results.
-- Numeric v1 rollback may retain this delivery; do not revert to the old application blindly.
-- Keep the adjusted self-practice index: restoring it can conflict with concurrent micro/full attempts.
