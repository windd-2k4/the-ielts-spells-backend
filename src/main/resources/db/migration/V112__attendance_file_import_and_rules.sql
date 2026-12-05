-- Additive migration. Recovery: roll back application, retain import evidence and nullable columns.
create table public.attendance_rules (
    course_id uuid primary key references public.courses(id) on delete cascade,
    minimum_attendance_percent integer check (minimum_attendance_percent between 1 and 100),
    late_minutes integer check (late_minutes between 0 and 240),
    early_leave_minutes integer check (early_leave_minutes between 0 and 240),
    time_zone text not null default 'Asia/Ho_Chi_Minh',
    confirmed boolean not null default false,
    updated_by uuid references public.profiles(id) on delete set null,
    updated_at timestamptz not null default now(),
    check (not confirmed or (minimum_attendance_percent is not null and late_minutes is not null and early_leave_minutes is not null))
);
alter table public.attendance_imports add column file_hash text;
alter table public.attendance_imports drop constraint if exists attendance_imports_source_check;
alter table public.attendance_imports add constraint attendance_imports_source_check check (source in ('csv', 'zoom_api', 'webhook', 'zoom_file'));
alter table public.attendance_records drop constraint if exists attendance_records_match_method_check;
alter table public.attendance_records add constraint attendance_records_match_method_check check (match_method in ('email', 'student_code', 'exact_name', 'fuzzy_name', 'manual', 'zoom', 'zoom_file'));
create unique index attendance_imports_session_file_hash on public.attendance_imports(session_id, file_hash) where file_hash is not null;
comment on column public.attendance_imports.file_hash is 'SHA256 of typed source contents; prevents duplicate imports per session';
