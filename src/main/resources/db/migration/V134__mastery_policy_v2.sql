create table public.adaptive_mastery_policies (
 version text primary key, parameters jsonb not null, created_at timestamptz not null default now()
);
insert into public.adaptive_mastery_policies values
('weighted-average-v1','{"algorithm":"v1","initialAlpha":0.2,"minimumAlpha":0.2,"decay":10,"supportCap":10,"recentWindow":10,"guessRates":{},"typeWeights":{},"defaultGuessRate":0,"defaultTypeWeight":1}',now()),
('weighted-average-v2','{"algorithm":"v2","initialAlpha":0.4,"minimumAlpha":0.05,"decay":10,"supportCap":20,"recentWindow":10,"guessRates":{"TRUE_FALSE_NOT_GIVEN":0.3333333333333333,"YES_NO_NOT_GIVEN":0.3333333333333333,"MULTIPLE_CHOICE":0.25},"typeWeights":{},"defaultGuessRate":0,"defaultTypeWeight":1}',now());
-- Parameter changes require a NEW version row; never change an existing version.
create function public.guard_mastery_policy_version() returns trigger language plpgsql as $$
begin raise exception 'Mastery policies are immutable; insert a new version'; end $$;
create trigger immutable_mastery_policy before update or delete on public.adaptive_mastery_policies
 for each row execute function public.guard_mastery_policy_version();
alter table public.adaptive_mastery_policies enable row level security;
revoke all on public.adaptive_mastery_policies from public,anon,authenticated;
alter table public.adaptive_learner_knowledge_states add column recent_outcomes jsonb not null default '[]';
-- Application rollback: select weighted-average-v1 and replay evidence. Retain additive schema.
