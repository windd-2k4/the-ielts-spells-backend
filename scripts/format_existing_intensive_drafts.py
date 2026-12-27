"""Format imported Reading paragraphs and repair one unsupported form group."""
import json
from pathlib import Path
from psycopg2.extras import Json
from import_intensive_lr_docs import DOCS, source_tabs, stable_id, title_for, skill_for
from repair_five_listening_drafts import connection
from stage_intensive_lr_structured import STAGED,source_filename,reading_html,plain_html,find_quote,utf16_len

formatted=[]
fixed=[]
with connection() as conn:
    with conn.cursor() as cur:
        for tab in source_tabs():
            title=title_for(tab)
            test_id=stable_id('test',DOCS[tab['doc']],tab['id'])
            cur.execute('select status,builder_content from tests where id=%s for update',(test_id,))
            status,current=cur.fetchone()
            if status!='DRAFT': continue
            if not (STAGED/(source_filename(title)+'.before')).exists(): continue
            original=json.loads(json.dumps(current,ensure_ascii=False))
            changed=False
            if skill_for(tab)=='READING':
                passage=current['passages'][0]
                old=passage.get('content') or ''
                if old and not old.lstrip().startswith('<p>'):
                    new=reading_html(title,old)
                    if new!=old:
                        passage['content']=new
                        text=plain_html(new)
                        for group in passage['questionGroups']:
                            for question in group['questions']:
                                quote=question.get('evidenceQuote') or ''
                                match=find_quote(text,quote)
                                if match:
                                    start,end,exact=match
                                    spans=question.get('evidenceSpans') or []
                                    span_id=(spans[0].get('id') if spans else str(stable_id('evidence',test_id,question['number'])))
                                    question['evidenceSpans']=[{'id':span_id,'mode':'DIRECT_QUOTE','start':utf16_len(text[:start]),'end':utf16_len(text[:end]),'quote':exact}]
                        changed=True
                        formatted.append(title)
            elif title=='L10_Booking a residential workshop':
                parts=current['parts']
                if parts[0]['questionGroups'][0]['typeFormat']=='FORM_COMPLETION':
                    staged=json.loads((STAGED/source_filename(title)).read_text(encoding='utf-8'))
                    parts[0]['questionGroups']=staged['parts'][0]['questionGroups']
                    changed=True
                    fixed.append(title)
            if changed:
                backup=STAGED/(source_filename(title)+'.before_format')
                assert not backup.exists(),backup
                backup.write_text(json.dumps(original,ensure_ascii=False),encoding='utf-8')
                cur.execute('update tests set builder_content=%s,updated_at=now() where id=%s',(Json(current),test_id))
print(json.dumps({'formatted':formatted,'fixed':fixed},ensure_ascii=False))
