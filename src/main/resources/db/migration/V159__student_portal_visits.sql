-- Only the most recent portal visit is retained. Rollback: leave the table unused.
create table public.student_portal_visits (
    student_id uuid primary key references public.student_profiles(user_id) on delete cascade,
    last_seen_at timestamptz not null default now()
);
create index student_portal_visits_recent on public.student_portal_visits(last_seen_at);
alter table public.student_portal_visits enable row level security;
