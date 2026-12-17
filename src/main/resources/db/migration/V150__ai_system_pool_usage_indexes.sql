-- Global System quota queries must not scan historical requests for every reservation.
create index ai_usage_source_day_idx on public.ai_usage_requests(source,created_at desc)
    include(feature,status,reserved_tokens,expires_at);
create index ai_usage_source_active_idx on public.ai_usage_requests(source,expires_at)
    where status='RESERVED';
