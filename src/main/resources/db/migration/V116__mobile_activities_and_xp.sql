-- Mobile activities logging & student wallet XP tracking (additive, safe for existing Web tables)
alter table if exists public.student_wallets
  add column if not exists total_xp integer not null default 0 check (total_xp >= 0);

create table if not exists public.student_mobile_activities (
  id uuid primary key default gen_random_uuid(),
  student_id uuid not null,
  activity_type text not null,
  score integer not null default 0,
  max_combo integer not null default 0,
  duration_seconds integer not null default 0,
  xp_earned integer not null default 0,
  metadata jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);

create index if not exists idx_mobile_activities_student_created
  on public.student_mobile_activities(student_id, created_at desc);

alter table public.student_mobile_activities enable row level security;
