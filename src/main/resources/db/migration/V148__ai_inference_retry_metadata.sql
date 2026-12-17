-- Null denotes historical inference records whose retry index was not captured.
alter table public.ai_usage_requests add column retry_index integer check(retry_index>=0);
