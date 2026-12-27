"""Apply only staged proposals with no QA issues to imported draft tests."""
import json
from pathlib import Path
import sys
from psycopg2.extras import Json
from import_intensive_lr_docs import DOCS, source_tabs, stable_id, title_for
from repair_five_listening_drafts import connection
from stage_intensive_lr_structured import STAGED, source_filename

sys.stdout.reconfigure(encoding='utf-8')
report=json.loads((STAGED/'report.json').read_text(encoding='utf-8'))
blocked={entry['title'] for entry in report['issues']}
applied=[]
skipped=[]
with connection() as conn:
    with conn.cursor() as cur:
        for tab in source_tabs():
            title=title_for(tab)
            if title in blocked: continue
            proposal_path=STAGED/source_filename(title)
            if not proposal_path.exists(): continue
            builder=json.loads(proposal_path.read_text(encoding='utf-8'))
            sections=builder.get('passages') or builder.get('parts') or []
            questions=[q for section in sections for group in section.get('questionGroups',[]) for q in group.get('questions',[])]
            if not questions or any(not q.get('correctAnswers') or not q.get('explanation') or not q.get('evidenceQuote') for q in questions):
                skipped.append((title,'incomplete questions')); continue
            test_id=stable_id('test',DOCS[tab['doc']],tab['id'])
            cur.execute('select status,builder_content from public.tests where id=%s for update',(test_id,))
            status,current=cur.fetchone()
            if status!='DRAFT' or current.get('sourceMaterial')!=builder.get('sourceMaterial'):
                skipped.append((title,'status or source mismatch')); continue
            current_groups=[g for section in current.get('passages',current.get('parts',[])) for g in section.get('questionGroups',[])]
            if current_groups:
                skipped.append((title,'already structured')); continue
            backup=STAGED/(source_filename(title)+'.before')
            if backup.exists():
                skipped.append((title,'backup already exists')); continue
            backup.write_text(json.dumps(current,ensure_ascii=False),encoding='utf-8')
            cur.execute('update public.tests set builder_content=%s,updated_at=now() where id=%s',(Json(builder),test_id))
            applied.append((title,len(questions)))
print(json.dumps({'applied':applied,'skipped':skipped},ensure_ascii=False))
