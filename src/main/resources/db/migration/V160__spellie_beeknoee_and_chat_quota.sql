alter table public.ai_provider_settings drop constraint ai_provider_settings_provider_check;
alter table public.ai_task_routes drop constraint ai_task_routes_provider_check;
alter table public.ai_provider_settings add constraint ai_provider_settings_provider_check
    check (provider in ('GEMINI','NVIDIA','OPENAI','ANTHROPIC','OPENROUTER','BEEKNOEE')
        or provider ~ '^CUSTOM_[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$');
alter table public.ai_task_routes add constraint ai_task_routes_provider_check
    check (provider in ('GEMINI','NVIDIA','OPENAI','ANTHROPIC','OPENROUTER','BEEKNOEE')
        or provider ~ '^CUSTOM_[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$');

alter table public.ai_access_provider_approvals drop constraint ai_access_provider_approvals_provider_check;
alter table public.ai_access_provider_approvals add constraint ai_access_provider_approvals_provider_check
    check (provider in ('GEMINI','NVIDIA','OPENAI','ANTHROPIC','OPENROUTER','BEEKNOEE'));
insert into public.ai_access_provider_approvals(provider,models)
-- During a rolling upgrade, pre-V160 readers cannot deserialize the new provider.
select 'BEEKNOEE','["bee-tok/deepseek-v4.1-flash-1214"]'::jsonb
where current_setting('app.defer_beeknoee',true) is distinct from 'on';

alter table public.ai_usage_requests add column tutor_continuation boolean not null default false;
