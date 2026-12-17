create table public.zoom_connection_settings (
    id smallint primary key check (id = 1),
    encrypted_settings text not null,
    updated_at timestamptz not null default now()
);
alter table public.zoom_attendance_sync_jobs add column chat_requested boolean not null default false;
alter table public.zoom_attendance_sync_jobs add column auto_draft_attempted_at timestamptz;
create index zoom_basic_draft_pending on public.zoom_attendance_sync_jobs(ended_at)
    where source='BASIC' and status='READY' and auto_drafted_at is null and auto_draft_attempted_at is null;
create table public.zoom_session_rooms (
    session_id uuid primary key references public.course_sessions(id) on delete cascade,
    state varchar(24) not null check (state in ('CREATING','READY','NEEDS_REVIEW')),
    meeting_id varchar(20),
    updated_at timestamptz not null default now()
);
create index zoom_session_rooms_meeting on public.zoom_session_rooms(meeting_id) where state='READY';
alter table public.zoom_connection_settings enable row level security;
alter table public.zoom_session_rooms enable row level security;
revoke all on public.zoom_connection_settings, public.zoom_session_rooms from public, anon, authenticated;
