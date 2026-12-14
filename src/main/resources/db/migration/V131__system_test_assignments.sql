-- Global checks use the same version-pinned, per-student attempt lifecycle.
-- Existing course assignments retain their scope and enrollment requirements.
alter table public.test_assignments alter column course_id drop not null;
alter table public.test_assignments
  add column audience text not null default 'COURSE',
  add column instructions text,
  add constraint test_assignment_audience_check check (
    (audience = 'COURSE' and course_id is not null)
    or (audience = 'SYSTEM' and course_id is null and session_id is null)
  ),
  add constraint test_assignment_instructions_length check (instructions is null or length(instructions) <= 2000);
create unique index uq_system_test_assignment_active_version
  on public.test_assignments(test_version_id) where audience = 'SYSTEM' and archived_at is null;
create index ix_system_test_assignment_window
  on public.test_assignments(opens_at, closes_at, created_at desc) where audience = 'SYSTEM' and archived_at is null;
