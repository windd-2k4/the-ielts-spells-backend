"""Apply a reviewed structured proposal to one imported DRAFT test."""
import argparse
import json
from pathlib import Path
from psycopg2.extras import Json
from import_intensive_lr_docs import DOCS, source_tabs, stable_id, title_for
from repair_five_listening_drafts import connection
from stage_intensive_lr_structured import STAGED, source_filename

parser=argparse.ArgumentParser()
parser.add_argument('--title',required=True)
args=parser.parse_args()
tab=next((t for t in source_tabs() if title_for(t)==args.title),None)
assert tab, args.title
proposal=STAGED/source_filename(args.title)
builder=json.loads(proposal.read_text(encoding='utf-8'))
report=json.loads((STAGED/'report.json').read_text(encoding='utf-8'))
entry=next((e for e in report['issues'] if e['title']==args.title),None)
assert not entry, entry
test_id=stable_id('test',DOCS[tab['doc']],tab['id'])
backup=STAGED/(source_filename(args.title)+'.before')
assert not backup.exists(),backup
with connection() as conn:
 with conn.cursor() as cur:
  cur.execute('select status,builder_content from public.tests where id=%s for update',(test_id,))
  status,current=cur.fetchone()
  assert status=='DRAFT'
  assert current['sourceMaterial']==builder['sourceMaterial']
  assert not (current.get('passages') or current.get('parts'))[0]['questionGroups']
  backup.write_text(json.dumps(current,ensure_ascii=False),encoding='utf-8')
  cur.execute('update public.tests set builder_content=%s,updated_at=now() where id=%s',(Json(builder),test_id))
print(json.dumps({'title':args.title,'testId':str(test_id),'questions':sum(len(g['questions']) for s in builder.get('passages',builder.get('parts',[])) for g in s['questionGroups'])},ensure_ascii=False))
