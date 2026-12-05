alter table public.ai_provider_settings drop constraint ai_provider_settings_provider_check;
alter table public.ai_task_routes drop constraint ai_task_routes_provider_check;
alter table public.ai_provider_settings add constraint ai_provider_settings_provider_check
    check (provider in ('GEMINI','NVIDIA','OPENAI','ANTHROPIC','OPENROUTER')
        or provider ~ '^CUSTOM_[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$');
alter table public.ai_task_routes add constraint ai_task_routes_provider_check
    check (provider in ('GEMINI','NVIDIA','OPENAI','ANTHROPIC','OPENROUTER')
        or provider ~ '^CUSTOM_[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$');
alter table public.ai_provider_settings add column display_name varchar(80);
alter table public.ai_provider_settings add column base_url varchar(500);
alter table public.ai_provider_settings add constraint ai_custom_provider_metadata_check
    check (provider not like 'CUSTOM_%' or
        (display_name is not null and length(trim(display_name)) > 0 and base_url is not null and length(base_url) > 0));
create unique index ai_custom_provider_name_unique on public.ai_provider_settings(lower(display_name))
    where provider like 'CUSTOM_%';
