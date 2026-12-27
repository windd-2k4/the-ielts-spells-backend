"""Create an original complete passage when supplied screenshots omit the middle."""
import json
from pathlib import Path
import requests
import time
from author_intensive_lr_with_gemini import env_value
from import_intensive_lr_docs import source_tabs,title_for
from stage_intensive_lr_structured import find_quote

base=Path(__file__).resolve().parents[2]
path=base/'intensive_lr_authored'/'R7_Living with Artificial Intelligence.json'
doc=json.loads(path.read_text(encoding='utf-8'))
section=doc['passages'][0]
tab=next(t for t in source_tabs() if title_for(t)=='R7_Living with Artificial Intelligence')
questions=[{'number':q['sourceQuestionNo'],'prompt':q['prompt'],'options':q.get('options'),
            'answer':q['correctAnswers'],'explanation':q['explanation']} for group in section['questionGroups'] for q in group['questions']]
task=f'''Write an ORIGINAL IELTS-style Reading passage titled Living with artificial intelligence. The user-supplied practice material omitted the middle of its passage, so compose a new, self-contained version rather than copying the Cambridge copyrighted original. The passage must be 700–900 English words and exactly 7 substantial paragraphs. Paragraph 1 introduces narrow AI versus AGI, paragraph 2 explains why machine intelligence can exceed human physical constraints, paragraphs 3–7 cover alignment of AI goals, King Midas as an analogy, imperfect human values, rights and freedom, and healthcare as in the supplied answer explanations. Preserve the logical facts required by every supplied question and answer. For NOT GIVEN items, do not introduce the missing claim. Keep questions and solutions out of the passage. Return JSON {{"content":string,"evidenceQuotes":{{"14":string,...,"26":string}}}}. Each evidence quote must be an EXACT contiguous substring of your new passage. For NOT GIVEN use the closest relevant context sentence and let the existing explanation clarify the absent detail. User-provided source context: {tab['text']}
Questions and expected answers: {json.dumps(questions,ensure_ascii=False)}'''
key=env_value('GEMINI_API_KEY')
api=env_value('GEMINI_BASE_URL') or 'https://generativelanguage.googleapis.com/v1beta'
for attempt in range(5):
    response=requests.post(f'{api}/models/gemini-2.5-flash:generateContent',headers={'x-goog-api-key':key},
        json={'contents':[{'role':'user','parts':[{'text':task}]}],
              'generationConfig':{'responseMimeType':'application/json','temperature':0.2,'maxOutputTokens':14000}},timeout=240)
    if response.status_code not in (429,500,502,503,504): break
    time.sleep(min(60,4*2**attempt))
response.raise_for_status()
payload=response.json()
text=''.join(p.get('text','') for candidate in payload.get('candidates',[]) for p in candidate.get('content',{}).get('parts',[]))
if not text: raise RuntimeError(str([c.get('finishReason') for c in payload.get('candidates',[])]))
result=json.loads(text)
content=result['content'].strip()
word_count=len(content.split())
assert 550<=word_count<=950,word_count
quotes=result['evidenceQuotes']
missing=[]
for group in section['questionGroups']:
    for q in group['questions']:
        key=str(q['sourceQuestionNo'])
        quote=quotes.get(key,'')
        if not find_quote(content,quote): missing.append(key)
assert not missing,missing
backup=path.with_suffix('.before_adaptation.json')
assert not backup.exists()
backup.write_bytes(path.read_bytes())
section['content']=content
for group in section['questionGroups']:
    for q in group['questions']:
        q['evidenceQuote']=quotes[str(q['sourceQuestionNo'])]
path.write_text(json.dumps(doc,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps({'words':word_count,'paragraphs':len(content.split('\n\n')),'quotes':len(quotes)}))
