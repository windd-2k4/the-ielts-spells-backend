-- Additive; recovery keeps captured evidence/jobs when rolling back the application.
alter table public.course_sessions add column zoom_meeting_uuid text;
create unique index course_sessions_zoom_instance_unique on public.course_sessions(zoom_meeting_uuid) where zoom_meeting_uuid is not null;
create index course_sessions_zoom_meeting_time on public.course_sessions(zoom_meeting_id, starts_at);
create table public.zoom_attendance_sync_jobs (
    id uuid primary key,
    meeting_uuid text not null unique,
    meeting_id text not null,
    meeting_started_at timestamptz not null,
    session_id uuid references public.course_sessions(id) on delete set null,
    status varchar(30) not null check (status in ('QUEUED','PROCESSING','RETRY','READY','NEEDS_MAPPING','FAILED')),
    attempts integer not null default 0,
    next_attempt_at timestamptz not null default now(),
    lease_token uuid,
    error_code text,
    evidence jsonb,
    evidence_hash text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);
create index zoom_sync_jobs_pending on public.zoom_attendance_sync_jobs(status,next_attempt_at);
create index zoom_sync_jobs_session on public.zoom_attendance_sync_jobs(session_id,meeting_started_at desc);
alter table public.zoom_attendance_sync_jobs enable row level security;
revoke all on public.zoom_attendance_sync_jobs from public, anon, authenticated;
