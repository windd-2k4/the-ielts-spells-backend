from repair_five_listening_drafts import connection

with connection() as conn:
    with conn.cursor() as cur:
        cur.execute("select catalog_collection, primary_skill, status, count(*) from public.tests group by 1,2,3 order by 1,2,3")
        print('COUNTS', cur.fetchall())
        cur.execute("select id, title, primary_skill, status, catalog_collection from public.tests where catalog_collection='INTENSIVE' order by title limit 100")
        for row in cur.fetchall():
            print('TEST', *row)
        cur.execute("select column_name, data_type, is_nullable from information_schema.columns where table_schema='public' and table_name='tests' order by ordinal_position")
        print('COLUMNS', cur.fetchall())
        cur.execute("select title, primary_skill, builder_content from public.tests where catalog_collection='INTENSIVE' and primary_skill in ('LISTENING','READING') order by title limit 2")
        for title, skill, builder in cur.fetchall():
            print('BUILDER', title, skill, str(builder)[:3500])
        cur.execute("select count(*), count(*) filter (where mime_type like 'audio/%') from public.learning_resource_files")
        print('MEDIA', cur.fetchone())
        cur.execute("select original_filename from public.learning_resource_files where mime_type like 'audio/%' order by created_at desc limit 12")
        print('AUDIO', cur.fetchall())
