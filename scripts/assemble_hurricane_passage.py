"""Assemble seven passage paragraphs from the user's overlapping screenshots."""
import json
from pathlib import Path
import re

base=Path(__file__).resolve().parents[2]
ocr=json.loads((base/'intensive_lr_hurricane_ocr.json').read_text(encoding='utf-8'))
section1=ocr['2'].split('2.DroporSelect')[0].removeprefix('DroporSelect').strip()
section2=ocr['1'].split('3.(DroporSelect')[0].strip()
section3=ocr['4'].split('3.DroporSelect')[1].split('DroporSelect')[0].strip()
section4=ocr['5'].split('4.DroporSelect')[1].split('5.DroporSelect')[0].strip()
section5=ocr['5'].split('5.DroporSelect')[1].strip()+'\nsix hours of the simulation and then travelled due north, leaving Kauai untouched.'
section6=ocr['7'].split('6.(DroporSelect')[1].split('7.')[0].strip()
section7=ocr['9'].split('7.( Drop or Select')[1].strip()

def clean(value):
    value=re.sub(r'\s*\n\s*',' ',value)
    value=re.sub(r'\s+',' ',value).strip()
    value=value.replace('elnents','elements').replace('storm.The','storm. The')
    return value

paragraphs=[clean(x) for x in (section1,section2,section3,section4,section5,section6,section7)]
assert all(len(x)>350 for x in paragraphs),[len(x) for x in paragraphs]
content='\n\n'.join(f'{chr(65+i)}. {part}' for i,part in enumerate(paragraphs))
path=base/'intensive_lr_authored'/'R3_Can hurricanes be moderated or diverted.json'
doc=json.loads(path.read_text(encoding='utf-8'))
backup=path.with_suffix('.before_ocr.json')
assert not backup.exists()
backup.write_bytes(path.read_bytes())
doc['passages'][0]['content']=content
path.write_text(json.dumps(doc,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps({'chars':len(content),'paragraphs':[len(x) for x in paragraphs]}))
