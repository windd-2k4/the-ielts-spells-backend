"""Replace invalid group-local gap templates in imported drafts."""
import json
from psycopg2.extras import Json
from import_intensive_lr_docs import DOCS,source_tabs,stable_id,title_for
from repair_five_listening_drafts import connection
from stage_intensive_lr_structured import STAGED,source_filename,GAP_TYPES

changed=[]
with connection() as conn:
    with conn.cursor() as cur:
        for tab in source_tabs():
            title=title_for(tab)
            path=STAGED/source_filename(title)
            staged=json.loads(path.read_text(encoding='utf-8'))
            test_id=stable_id('test',DOCS[tab['doc']],tab['id'])
            cur.execute('select status,builder_content from tests where id=%s for update',(test_id,))
            status,current=cur.fetchone()
            if status!='DRAFT': continue
            assert current['sourceMaterial']==staged['sourceMaterial']
            current_sections=current.get('passages') or current.get('parts')
            staged_sections=staged.get('passages') or staged.get('parts')
            if not current_sections or not current_sections[0].get('questionGroups'): continue
            before=json.loads(json.dumps(current,ensure_ascii=False))
            fixes=0
            current_groups=current_sections[0]['questionGroups']
            staged_groups={g['id']:g for g in staged_sections[0]['questionGroups']}
            for group in current_groups:
                if group['typeFormat'] not in GAP_TYPES: continue
                expected=staged_groups.get(group['id'])
                if not expected: continue
                if group.get('gapFillTemplate')!=expected.get('gapFillTemplate'):
                    group['gapFillTemplate']=expected['gapFillTemplate']
                    fixes+=1
            if fixes:
                backup=STAGED/(source_filename(title)+'.before_gap_fix')
                assert not backup.exists(),backup
                backup.write_text(json.dumps(before,ensure_ascii=False),encoding='utf-8')
                cur.execute('update tests set builder_content=%s,updated_at=now() where id=%s',(Json(current),test_id))
                changed.append((title,fixes))
print(json.dumps({'changed':changed},ensure_ascii=False))
