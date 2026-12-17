alter table public.adaptive_recommendations add column assessment_policy_version text
  not null default 'legacy-evidence-rule';
alter table public.adaptive_learner_knowledge_states add column assessment_policy_version text
  not null default 'legacy-evidence-rule';
alter table public.adaptive_recommendations add column confirmation_evidence_threshold integer,
  add column evidence_count_at_decision integer,
  add column evidence_count_after integer;
-- Preserve historical decisions as legacy. New decisions snapshot the current
-- evidence-sufficiency rule separately from the immutable numeric model version.
-- Rollback: retain this additive column; switch to the previous app if needed.
