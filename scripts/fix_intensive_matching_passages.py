"""Sync paragraph layout and matching paragraph bank in imported Reading drafts."""
import json
from psycopg2.extras import Json
from import_intensive_lr_docs import DOCS,source_tabs,stable_id,title_for,skill_for
from repair_five_listening_drafts import connection
from stage_intensive_lr_structured import STAGED,source_filename

changed=[]
with connection() as conn:
    with conn.cursor() as cur:
        for tab in source_tabs():
            if skill_for(tab)!='READING': continue
            title=title_for(tab)
            staged=json.loads((STAGED/source_filename(title)).read_text(encoding='utf-8'))
            test_id=stable_id('test',DOCS[tab['doc']],tab['id'])
            cur.execute('select status,builder_content from tests where id=%s for update',(test_id,))
            status,current=cur.fetchone()
            if status!='DRAFT' or current['sourceMaterial']!=staged['sourceMaterial']: continue
            oldpass=current['passages'][0]
            newpass=staged['passages'][0]
            before=json.loads(json.dumps(current,ensure_ascii=False))
            fixes=[]
            if oldpass['content']!=newpass['content']:
                oldpass['content']=newpass['content']
                fixes.append('paragraphs')
            by_group={g['id']:g for g in newpass['questionGroups']}
            for group in oldpass['questionGroups']:
                replacement=by_group.get(group['id'])
                if not replacement: continue
                if group['typeFormat']=='MATCHING_INFORMATION' and group.get('sharedOptions')!=replacement.get('sharedOptions'):
                    group['sharedOptions']=replacement['sharedOptions']
                    group['allowOptionReused']=replacement['allowOptionReused']
                    fixes.append('matching bank')
                by_question={q['id']:q for q in replacement['questions']}
                for q in group['questions']:
                    newq=by_question.get(q['id'])
                    if not newq: continue
                    if q.get('correctAnswers')!=newq.get('correctAnswers') and group['typeFormat']=='MATCHING_INFORMATION':
                        q['correctAnswers']=newq['correctAnswers']
                    if q.get('evidenceSpans')!=newq.get('evidenceSpans'):
                        q['evidenceSpans']=newq.get('evidenceSpans') or []
            if fixes:
                backup=STAGED/(source_filename(title)+'.before_matching_paragraph_fix')
                assert not backup.exists(),backup
                backup.write_text(json.dumps(before,ensure_ascii=False),encoding='utf-8')
                cur.execute('update tests set builder_content=%s,updated_at=now() where id=%s',(Json(current),test_id))
                changed.append((title,fixes))
print(json.dumps({'changed':changed},ensure_ascii=False))
