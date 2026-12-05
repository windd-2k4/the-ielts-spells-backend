create table public.student_plan_upgrade_requests (
    id uuid primary key default gen_random_uuid(),
    student_id uuid not null references public.student_profiles(user_id) on delete cascade,
    status text not null default 'PENDING' check (status in ('PENDING','APPROVED','REJECTED')),
    requested_at timestamptz not null default now(),
    resolved_at timestamptz,
    resolved_by uuid,
    check ((status = 'PENDING' and resolved_at is null and resolved_by is null)
        or (status <> 'PENDING' and resolved_at is not null and resolved_by is not null))
);
create unique index student_plan_upgrade_pending_idx on public.student_plan_upgrade_requests(student_id) where status='PENDING';
create index student_plan_upgrade_student_idx on public.student_plan_upgrade_requests(student_id,requested_at desc);
create index student_plan_upgrade_queue_idx on public.student_plan_upgrade_requests(requested_at,id) where status='PENDING';
alter table public.student_plan_upgrade_requests enable row level security;
revoke all on public.student_plan_upgrade_requests from anon,authenticated;
