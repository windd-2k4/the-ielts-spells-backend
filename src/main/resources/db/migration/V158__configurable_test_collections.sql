create table public.test_catalog_collections (
    code varchar(16) primary key,
    name varchar(120) not null,
    sort_order integer not null,
    created_at timestamptz not null default now()
);

create unique index test_catalog_collections_name_unique
    on public.test_catalog_collections (lower(name));

insert into public.test_catalog_collections (code, name, sort_order) values
    ('INTENSIVE', 'Đề Intensive Listening Reading', 10),
    ('FREE', 'Final Test', 20),
    ('VOL', 'Đề Vol', 30);

alter table public.tests drop constraint tests_catalog_collection_check;
alter table public.test_collection_covers drop constraint test_collection_covers_collection_check;

alter table public.tests
    add constraint tests_catalog_collection_fk foreign key (catalog_collection)
    references public.test_catalog_collections(code);

alter table public.test_collection_covers
    add constraint test_collection_covers_collection_fk foreign key (collection)
    references public.test_catalog_collections(code);
