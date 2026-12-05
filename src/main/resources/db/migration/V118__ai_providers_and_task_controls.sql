alter table public.ai_provider_settings drop constraint ai_provider_settings_provider_check;
alter table public.ai_provider_settings add constraint ai_provider_settings_provider_check
    check (provider in ('GEMINI','NVIDIA','OPENAI','ANTHROPIC','OPENROUTER'));
alter table public.ai_task_routes drop constraint ai_task_routes_provider_check;
alter table public.ai_task_routes add constraint ai_task_routes_provider_check
    check (provider in ('GEMINI','NVIDIA','OPENAI','ANTHROPIC','OPENROUTER'));
alter table public.ai_provider_settings add column registered boolean not null default true;
alter table public.ai_provider_settings add column models jsonb
    check (models is null or jsonb_typeof(models) = 'array');
create table public.ai_task_settings (
    task text primary key check (task in ('IMPORT','CHAT','QUIZ','WRITING','SPEAKING','DICTIONARY','SPEAKING_FOLLOW_UP')),
    enabled boolean not null default true
);
alter table public.ai_task_settings enable row level security;
revoke all on public.ai_task_settings from anon, authenticated;
