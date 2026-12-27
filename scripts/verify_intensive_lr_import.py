"""Verify and repair display order/names for the supplied source drafts."""
import json
from psycopg2.extras import Json
from import_intensive_lr_docs import source_tabs, image_paths, stable_id, DOCS, title_for, skill_for
from repair_five_listening_drafts import connection

tabs = source_tabs()
assert len(tabs) == 138
updated = 0
with connection() as conn:
    with conn.cursor() as cur:
        for tab in tabs:
            test_id = stable_id('test', DOCS[tab['doc']], tab['id'])
            cur.execute('select title,status,primary_skill,catalog_collection,builder_content from public.tests where id=%s for update', (test_id,))
            row = cur.fetchone()
            assert row is not None, tab['title']
            title,status,skill,collection,builder = row
            assert status == 'DRAFT' and skill == skill_for(tab) and collection == 'INTENSIVE', tab['title']
            source = builder['sourceMaterial']
            existing = {x['filename']: x for x in source['screenshots']}
            ordered = [{**existing[path.name], 'altText': f"Ảnh đề {i + 1} - {tab['title']}"}
                       for i, path in enumerate(image_paths(tab))]
            assert ordered and set(existing) == {path.name for path in image_paths(tab)}, (tab['title'], len(ordered), len(source['screenshots']))
            source['screenshots'] = ordered
            if tab['doc'] == 0 and tab['index'] == 74:
                source['answerExplanationEvidenceText'] = tab['text']
                source['documentUrl'] = tab['source_url']
            next_title = title_for(tab)
            cur.execute('update public.tests set title=%s,builder_content=%s,updated_at=now() where id=%s',
                        (next_title, Json(builder), test_id))
            updated += 1
        cur.execute("""select primary_skill,count(*),count(*) filter (where builder_content#>>'{sourceMaterial,answerExplanationEvidenceText}' is not null),
                       count(*) filter (where jsonb_array_length(builder_content#>'{sourceMaterial,screenshots}') > 0)
                       from public.tests where status='DRAFT' and catalog_collection='INTENSIVE' group by 1 order by 1""")
        stats = cur.fetchall()
        cur.execute("""select count(*) from public.tests where status='DRAFT' and catalog_collection='INTENSIVE'
                       and primary_skill='LISTENING' and builder_content#>>'{parts,0,audioUrl}' is not null""")
        audio_count = cur.fetchone()[0]
print(json.dumps({'updated':updated,'stats':stats,'listeningAudio':audio_count},ensure_ascii=False))
