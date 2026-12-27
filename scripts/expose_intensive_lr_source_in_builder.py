"""Expose imported images in draft groups, keeping answer keys private."""
import json
from psycopg2.extras import Json
from import_intensive_lr_docs import source_tabs, stable_id, DOCS, skill_for
from repair_five_listening_drafts import connection


tabs = source_tabs()
with connection() as conn:
    with conn.cursor() as cur:
        for tab in tabs:
            test_id = stable_id('test', DOCS[tab['doc']], tab['id'])
            cur.execute('select builder_content,primary_skill,status from public.tests where id=%s for update', (test_id,))
            builder, skill, status = cur.fetchone()
            assert status == 'DRAFT' and skill == skill_for(tab)
            source = builder['sourceMaterial']
            images = [('Ảnh đề', item) for item in source['screenshots']] + [('Sơ đồ', item) for item in source['diagrams']]
            groups = []
            for index, (label, item) in enumerate(images, 1):
                groups.append({
                    'id': f"group-{stable_id('source-group', test_id, index)}",
                    'title': f'{label} {index}/{len(images)}', 'titleMode': 'CUSTOM',
                    'startQuestionNo': 1, 'endQuestionNo': 1,
                    'typeFormat': 'FILL_IN_BLANK',
                    'instructions': 'Ảnh đề gốc để nhập câu hỏi vào bản nháp.' if label == 'Ảnh đề' else 'Sơ đồ gốc của đề.',
                    'illustration': item, 'questions': [], 'isCollapsed': True,
                })
            if skill == 'READING':
                builder['passages'][0]['questionGroups'] = groups
            else:
                builder['parts'][0]['questionGroups'] = groups
            cur.execute('update public.tests set builder_content=%s,updated_at=now() where id=%s', (Json(builder), test_id))
        cur.execute("""select primary_skill,count(*),sum(jsonb_array_length(coalesce(builder_content#>'{parts,0,questionGroups}',builder_content#>'{passages,0,questionGroups}')))
                       from public.tests where status='DRAFT' and catalog_collection='INTENSIVE' group by 1 order by 1""")
        stats = cur.fetchall()
print(json.dumps({'tests':len(tabs),'stats':stats},ensure_ascii=False))
