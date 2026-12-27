"""Transcribe the passage from the five user-provided source screenshots."""
import base64
import json
from pathlib import Path
import requests
from author_intensive_lr_with_gemini import env_value

base=Path(__file__).resolve().parents[2]
path=base/'intensive_lr_authored'/'R7_Living with Artificial Intelligence.json'
doc=json.loads(path.read_text(encoding='utf-8'))
assert doc['passages'][0]['content']=='<p>Passage content not provided in source data.</p>'
parts=[{'text':'These are five sequential screenshots of one IELTS reading passage supplied by the user. Transcribe ONLY the complete English reading passage in exact order, including the italic introductory question. Keep original paragraphs separated by blank lines. Exclude all questions, answers and explanations. Return JSON {"content":string}.'}]
for number in range(1,6):
    asset=base/'test_bank_import_assets'/f'doc0_tab022_{number:02}.png'
    parts.append({'inline_data':{'mime_type':'image/png','data':base64.b64encode(asset.read_bytes()).decode('ascii')}})
key=env_value('GEMINI_API_KEY')
api=env_value('GEMINI_BASE_URL') or 'https://generativelanguage.googleapis.com/v1beta'
response=requests.post(f'{api}/models/gemini-2.5-flash:generateContent',headers={'x-goog-api-key':key},
    json={'contents':[{'role':'user','parts':parts}], 'generationConfig':{'responseMimeType':'application/json','temperature':0,'maxOutputTokens':12000}},timeout=240)
response.raise_for_status()
payload=response.json()
text=''.join(p.get('text','') for candidate in payload.get('candidates',[]) for p in candidate.get('content',{}).get('parts',[]))
content=json.loads(text)['content'].strip()
print(json.dumps({'transcribedChars':len(content),'hasKeyPhrase':'this restriction is very temporary' in content.lower(),'start':content[:150],'end':content[-250:]}))
assert len(content)>=3000 and 'this restriction is very temporary' in content.lower()
backup=path.with_suffix('.before_ocr.json')
assert not backup.exists()
backup.write_bytes(path.read_bytes())
doc['passages'][0]['content']=content
path.write_text(json.dumps(doc,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps({'chars':len(content),'paragraphs':len(content.split('\n\n'))}))
