-- A null actor identifies a server-generated draft; human actions retain their profile UUID.
alter table public.attendance_sheet_audits alter column actor_id drop not null;
