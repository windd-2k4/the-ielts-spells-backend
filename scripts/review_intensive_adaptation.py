"""Independent answerability review for the passage adapted from incomplete screenshots."""
import json
from pathlib import Path
import requests
from author_intensive_lr_with_gemini import env_value
from stage_intensive_lr_structured import plain_html

base=Path(__file__).resolve().parents[2]
proposal=json.loads((base/'intensive_lr_authored'/'R7_Living with Artificial Intelligence.json').read_text(encoding='utf-8'))
section=proposal['passages'][0]
questions=[{'number':q['sourceQuestionNo'],'prompt':q['prompt'],'options':q.get('options'),
            'answer':q['correctAnswers'],'evidenceQuote':q['evidenceQuote']} for g in section['questionGroups'] for q in g['questions']]
task=f'''Act as a strict IELTS Reading editor. Independently verify each answer against the passage text below. For each question, say whether the given answer follows from the passage and whether the cited evidence is relevant. Check NOT GIVEN answers carefully: if the passage actually states or contradicts the claim, flag it. Return JSON {{"checks":[{{"number":integer,"answerSupported":boolean,"evidenceRelevant":boolean,"reason":string}}]}}. Do not assume the existing key is correct.
Passage: {plain_html(section['content'])}
Questions: {json.dumps(questions,ensure_ascii=False)}'''
key=env_value('GEMINI_API_KEY');api=env_value('GEMINI_BASE_URL') or 'https://generativelanguage.googleapis.com/v1beta'
response=requests.post(f'{api}/models/gemini-2.5-flash:generateContent',headers={'x-goog-api-key':key},
    json={'contents':[{'role':'user','parts':[{'text':task}]}],
          'generationConfig':{'responseMimeType':'application/json','temperature':0,'maxOutputTokens':8000}},timeout=240)
response.raise_for_status()
payload=response.json()
text=''.join(part.get('text','') for c in payload.get('candidates',[]) for part in c.get('content',{}).get('parts',[]))
result=json.loads(text)
(base/'intensive_lr_adaptation_review.json').write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps({'checked':len(result['checks']),'flagged':[q for q in result['checks'] if not q['answerSupported'] or not q['evidenceRelevant']]},ensure_ascii=False))
