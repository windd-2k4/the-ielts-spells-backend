alter table public.learning_resource_files
  drop constraint if exists learning_resource_files_storage_provider_check;

alter table public.learning_resource_files
  add constraint learning_resource_files_storage_provider_check
  check (storage_provider in ('LOCAL', 'SUPABASE', 'R2'));

comment on column public.learning_resource_files.storage_provider is
  'Object provider for this file: LOCAL, SUPABASE or private Cloudflare R2.';
