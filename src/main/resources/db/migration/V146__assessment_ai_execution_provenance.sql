-- Metadata only; no score, publication, rubric or historical result is changed.
alter table public.writing_evaluations add column ai_access jsonb check (ai_access is null or jsonb_typeof(ai_access)='object');
alter table public.speaking_evaluations add column ai_access jsonb check (ai_access is null or jsonb_typeof(ai_access)='object');
