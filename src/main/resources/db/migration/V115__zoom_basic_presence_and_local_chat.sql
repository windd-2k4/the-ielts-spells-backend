-- Additive. Roll back application only; retain presence evidence and revoke device tickets.
alter table public.zoom_attendance_sync_jobs
    add column source varchar(10) not null default 'CLOUD' check (source in ('CLOUD','BASIC')),
    add column ended_at timestamptz,
    add column chat_evidence jsonb,
    add column auto_drafted_at timestamptz;
alter table public.zoom_attendance_sync_jobs drop constraint zoom_attendance_sync_jobs_status_check;
alter table public.zoom_attendance_sync_jobs add constraint zoom_attendance_sync_jobs_status_check
    check (status in ('QUEUED','PROCESSING','RETRY','READY','NEEDS_MAPPING','FAILED','LIVE','WAITING_CHAT'));
create table public.zoom_presence_events (
    event_hash varchar(64) primary key,
    job_id uuid not null references public.zoom_attendance_sync_jobs(id) on delete cascade,
    participant_key text not null,
    display_name varchar(200) not null,
    email varchar(254),
    event_type varchar(10) not null check (event_type in ('JOIN','LEAVE')),
    occurred_at timestamptz not null
);
create index zoom_presence_job_time on public.zoom_presence_events(job_id,occurred_at);
create table public.zoom_local_chat_tickets (
    token_hash varchar(64) primary key,
    job_id uuid not null references public.zoom_attendance_sync_jobs(id) on delete cascade,
    issued_by uuid not null references public.profiles(id) on delete cascade,
    expires_at timestamptz not null,
    revoked boolean not null default false
);
create index zoom_chat_ticket_job on public.zoom_local_chat_tickets(job_id);
alter table public.zoom_presence_events enable row level security;
alter table public.zoom_local_chat_tickets enable row level security;
revoke all on public.zoom_presence_events, public.zoom_local_chat_tickets from public, anon, authenticated;
