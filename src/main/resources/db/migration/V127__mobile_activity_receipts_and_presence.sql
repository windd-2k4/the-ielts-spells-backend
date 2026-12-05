-- Learning/game state only. No payment, invoice or billing structures.
alter table public.student_mobile_activities add column client_event_id uuid;
create unique index uq_mobile_activity_client_event
  on public.student_mobile_activities(student_id, client_event_id)
  where client_event_id is not null;

create table public.student_presence (
  student_id uuid primary key references public.profiles(id) on delete cascade,
  activity text not null check (activity in ('ONLINE','OFFLINE','IN_MATCH','IN_PRACTICE','BUSY')),
  last_seen_at timestamptz not null default now()
);
alter table public.student_presence enable row level security;
-- Backend JWT authorization owns writes; no direct client policies.
