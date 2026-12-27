"""Recover full Reading passage text from screenshots supplied by the user."""
import base64
import json
from pathlib import Path
import requests
from author_intensive_lr_with_gemini import env_value
from import_intensive_lr_docs import source_tabs,title_for,DOCS,stable_id
from repair_five_listening_drafts import connection
from stage_intensive_lr_structured import source_filename

base=Path(__file__).resolve().parents[2]
targets=['R3_Can hurricanes be moderated or diverted']
key=env_value('GEMINI_API_KEY')
api=env_value('GEMINI_BASE_URL') or 'https://generativelanguage.googleapis.com/v1beta'
with connection() as conn:
    with conn.cursor() as cur:
        for title in targets:
            tab=next(t for t in source_tabs() if title_for(t)==title)
            test_id=stable_id('test',DOCS[tab['doc']],tab['id'])
            cur.execute('select builder_content from tests where id=%s',(test_id,))
            source=cur.fetchone()[0]['sourceMaterial']
            assets=sorted({base/'test_bank_import_assets'/s['filename'] for s in source['screenshots']})
            parts=[{'text':f'''These screenshots were supplied by the user and show the complete Reading exercise titled {title}. The images may appear out of order. Transcribe ONLY the complete English READING PASSAGE, placing its paragraphs in logical order. Keep section labels (A, B, C etc.) when present. Exclude answer widgets, questions, answer choices, explanations, page headers and navigation. Use exact original wording rather than summarizing. Return JSON {{"content":string}} with blank lines between paragraphs.'''}]
            for asset in assets:
                parts.append({'text':asset.name})
                parts.append({'inline_data':{'mime_type':'image/png','data':base64.b64encode(asset.read_bytes()).decode('ascii')}})
            response=requests.post(f'{api}/models/gemini-2.5-flash:generateContent',headers={'x-goog-api-key':key},
                json={'contents':[{'role':'user','parts':parts}], 'generationConfig':{'responseMimeType':'application/json','temperature':0,'maxOutputTokens':18000}},timeout=240)
            response.raise_for_status()
            payload=response.json()
            text=''.join(p.get('text','') for candidate in payload.get('candidates',[]) for p in candidate.get('content',{}).get('parts',[]))
            if not text:
                print(json.dumps({'title':title,'candidates':[{'finishReason':c.get('finishReason'),'parts':len(c.get('content',{}).get('parts',[]))} for c in payload.get('candidates',[])]}),flush=True)
            content=json.loads(text)['content'].strip()
            print(json.dumps({'title':title,'chars':len(content),'paragraphs':len(content.split('\n\n'))},ensure_ascii=False),flush=True)
            assert len(content)>3000, 'Passage is still too short'
            path=base/'intensive_lr_authored'/source_filename(title)
            doc=json.loads(path.read_text(encoding='utf-8'))
            backup=path.with_suffix('.before_ocr.json')
            assert not backup.exists()
            backup.write_bytes(path.read_bytes())
            doc['passages'][0]['content']=content
            path.write_text(json.dumps(doc,ensure_ascii=False,indent=2),encoding='utf-8')
