alter table public.adaptive_recommendations
  add column decision_source text not null default 'AUTOMATIC'
    check (decision_source in ('AUTOMATIC', 'MANUAL', 'RECALCULATED')),
  add column created_by uuid;
