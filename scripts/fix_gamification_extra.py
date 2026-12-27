"""Remove an unnumbered example that was mistaken for a question."""
import json
from pathlib import Path
p=Path(__file__).resolve().parents[2]/'intensive_lr_authored'/'L9_Gamification.json'
doc=json.loads(p.read_text(encoding='utf-8'))
questions=doc['parts'][0]['questionGroups'][0]['questions']
assert len(questions)==11 and not questions[6].get('correctAnswers')
assert 'overseas local authority' in questions[6]['prompt']
backup=p.with_suffix('.before_extra_fix.json')
assert not backup.exists()
backup.write_bytes(p.read_bytes())
questions.pop(6)
for i,q in enumerate(questions,1):
    q['number']=i
    q['sourceQuestionNo']=i
p.write_text(json.dumps(doc,ensure_ascii=False,indent=2),encoding='utf-8')
