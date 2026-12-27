"""Keep imported answer keys in sourceMaterial, away from student facing fields."""
import json
from psycopg2.extras import Json
from import_intensive_lr_docs import DOCS, source_tabs, stable_id
from repair_five_listening_drafts import connection

PREFIX = '<h2>Tư liệu nguồn: đáp án, giải thích và bằng chứng</h2>'
changed = {'READING': 0, 'LISTENING': 0}
with connection() as conn:
    with conn.cursor() as cur:
        for tab in source_tabs():
            test_id = stable_id('test', DOCS[tab['doc']], tab['id'])
            cur.execute('select primary_skill,status,builder_content from public.tests where id=%s for update', (test_id,))
            skill, status, builder = cur.fetchone()
            assert status == 'DRAFT' and builder['sourceMaterial']['answerExplanationEvidenceText']
            section = (builder['passages'] if skill == 'READING' else builder['parts'])[0]
            field = 'content' if skill == 'READING' else 'transcriptHtml'
            if section.get(field, '').startswith(PREFIX):
                section[field] = ''
                cur.execute('update public.tests set builder_content=%s,updated_at=now() where id=%s',
                            (Json(builder), test_id))
                changed[skill] += 1
            cur.execute('update public.tests set description=%s where id=%s and description=%s',
                        ('Bản nháp tư liệu nguồn: ảnh đề và lời giải lưu riêng để soạn câu hỏi.', test_id,
                         'Tư liệu nguồn từ Google Docs; xem ảnh đề và lời giải trong Test Builder.'))
print(json.dumps(changed))
