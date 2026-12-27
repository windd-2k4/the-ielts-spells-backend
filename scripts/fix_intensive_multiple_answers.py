"""Correct three staged multiple-answer groups in already imported drafts."""
import json
from pathlib import Path
from psycopg2.extras import Json
from import_intensive_lr_docs import DOCS, source_tabs, stable_id, title_for
from repair_five_listening_drafts import connection
from stage_intensive_lr_structured import STAGED, source_filename

targets={'L16_T1_Moving Office','L18_T1_Forensic Linguistics','L18_T1_Walking Holiday'}
with connection() as conn:
    with conn.cursor() as cur:
        for tab in source_tabs():
            title=title_for(tab)
            if title not in targets: continue
            proposal=json.loads((STAGED/source_filename(title)).read_text(encoding='utf-8'))
            test_id=stable_id('test',DOCS[tab['doc']],tab['id'])
            cur.execute('select status,builder_content from public.tests where id=%s for update',(test_id,))
            status,current=cur.fetchone()
            assert status=='DRAFT' and current['sourceMaterial']==proposal['sourceMaterial']
            assert any(g['typeFormat']=='MULTIPLE_ANSWERS' for s in current['parts'] for g in s['questionGroups'])
            backup=STAGED/(source_filename(title)+'.before_multiple_answer_fix')
            assert not backup.exists()
            backup.write_text(json.dumps(current,ensure_ascii=False),encoding='utf-8')
            cur.execute('update public.tests set builder_content=%s,updated_at=now() where id=%s',(Json(proposal),test_id))
            print(title)
