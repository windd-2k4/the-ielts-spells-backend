-- Additive model-management history. No historical changes are fabricated.
create table public.adaptive_model_audit (
  id uuid primary key default gen_random_uuid(),
  actor_id uuid not null,
  action text not null,
  object_type text not null,
  object_key text not null,
  summary text not null,
  before_value jsonb,
  after_value jsonb,
  occurred_at timestamptz not null default now()
);
create index idx_adaptive_model_audit_time on public.adaptive_model_audit(occurred_at desc, id);
create index idx_adaptive_model_audit_object on public.adaptive_model_audit(object_type, object_key, occurred_at desc);
