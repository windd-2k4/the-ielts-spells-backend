alter table public.tests
  add column catalog_collection varchar(16);

alter table public.tests
  add constraint tests_catalog_collection_check
  check (catalog_collection in ('INTENSIVE', 'FREE', 'VOL'));
