-- Existing ordinary-chat provider approval does not authorize learning-data processing.
alter table ai_access_provider_approvals add column learning_context_enabled boolean not null default false;
