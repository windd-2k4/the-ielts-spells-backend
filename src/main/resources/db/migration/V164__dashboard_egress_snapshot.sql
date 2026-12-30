create table public.dashboard_egress_snapshot (
    organization text primary key,
    used_gb numeric(20,9) not null check (used_gb >= 0),
    quota_gb numeric(20,9) not null check (quota_gb > 0),
    cycle_start date not null,
    cycle_end date not null,
    observed_at timestamptz not null default now(),
    check (cycle_end - cycle_start between 1 and 60)
);
alter table public.dashboard_egress_snapshot enable row level security;
revoke all on public.dashboard_egress_snapshot from anon, authenticated;
