-- Additive, nullable fields preserve existing leads; no backfill is required.
-- Recovery: roll back the application release while retaining these columns and submitted data.
alter table public.leads add column if not exists current_level text;
alter table public.leads add column if not exists interested_program text;
alter table public.leads add column if not exists notes text;
