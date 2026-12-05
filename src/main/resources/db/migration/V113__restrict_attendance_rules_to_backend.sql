-- Business rules are accessed through the authorized Spring API only.
-- Migration owner (backend connection) retains access; no direct Supabase client CRUD.
alter table public.attendance_rules enable row level security;
revoke all on public.attendance_rules from public, anon, authenticated;
-- Recovery: keep these protections when rolling back the application.
