-- Intentionally no backfill from client-writable placement rows or V132 metadata.
create table public.verified_placement_reading (
  placement_id uuid primary key references public.student_placement_tests(id) on delete cascade,
  student_id uuid not null references public.student_profiles(user_id),
  attempt_id uuid not null references public.test_attempts(id),
  linked_at timestamptz not null default now(),
  reading_band numeric(2,1),
  verified_at timestamptz,
  check ((reading_band is null) = (verified_at is null))
);
alter table public.verified_placement_reading enable row level security;
revoke all on public.verified_placement_reading from public, anon, authenticated;
-- No browser policies. Access is through the backend database role only.
