create table public.test_collection_covers (
    collection varchar(16) primary key
        check (collection in ('INTENSIVE', 'FREE', 'VOL')),
    content_type varchar(32) not null
        check (content_type in ('image/png', 'image/jpeg', 'image/webp')),
    updated_at timestamptz not null default now()
);
