"""Apply answer normalization confirmed by the Reading publication validator."""
import json
from psycopg2.extras import Json
from import_intensive_lr_docs import DOCS,source_tabs,stable_id,title_for
from repair_five_listening_drafts import connection
from stage_intensive_lr_structured import STAGED,source_filename

targets={'R12_Linguistic diversity','R13_Rubber','R14_Dolls through the ages','R4_Lean Production','R5_The History of Chocolate'}
updated=[]
with connection() as conn:
    with conn.cursor() as cur:
        for tab in source_tabs():
            title=title_for(tab)
            if title not in targets:continue
            staged=json.loads((STAGED/source_filename(title)).read_text(encoding='utf-8'))
            test_id=stable_id('test',DOCS[tab['doc']],tab['id'])
            cur.execute('select status,builder_content from tests where id=%s for update',(test_id,))
            status,current=cur.fetchone()
            assert status=='DRAFT' and current['sourceMaterial']==staged['sourceMaterial']
            before=json.loads(json.dumps(current,ensure_ascii=False))
            by_group={g['id']:g for g in staged['passages'][0]['questionGroups']}
            count=0
            for group in current['passages'][0]['questionGroups']:
                new_group=by_group[group['id']]
                if group['typeFormat']!=new_group['typeFormat']:
                    group['typeFormat']=new_group['typeFormat'];count+=1
                by_question={q['id']:q for q in new_group['questions']}
                for question in group['questions']:
                    replacement=by_question[question['id']]
                    for field in ('typeFormat','correctAnswers','acceptableAnswers'):
                        if question.get(field)!=replacement.get(field):
                            question[field]=replacement[field];count+=1
            assert count>0,title
            backup=STAGED/(source_filename(title)+'.before_strict_fix')
            assert not backup.exists(),backup
            backup.write_text(json.dumps(before,ensure_ascii=False),encoding='utf-8')
            cur.execute('update tests set builder_content=%s,updated_at=now() where id=%s',(Json(current),test_id))
            updated.append((title,count))
print(json.dumps(updated,ensure_ascii=False))
