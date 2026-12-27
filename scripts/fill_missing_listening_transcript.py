"""Pull a missing transcript from the source page linked in the user's document."""
import json
import re
from pathlib import Path
import requests
from lxml import html
from import_intensive_lr_docs import source_tabs, title_for
from stage_intensive_lr_structured import source_filename

out=Path(__file__).resolve().parents[2]/'intensive_lr_authored'
for tab in source_tabs():
    title=title_for(tab)
    path=out/source_filename(title)
    if not path.exists(): continue
    proposal=json.loads(path.read_text(encoding='utf-8'))
    parts=proposal.get('parts') or []
    if len(parts)!=1 or parts[0].get('transcriptHtml'): continue
    match=re.search(r'https?://[^\s<>]+',tab['text'])
    if not match: continue
    url=match.group(0).rstrip('.,)')
    response=requests.get(url,timeout=30)
    response.raise_for_status()
    root=html.fromstring(response.content)
    headings=[node for node in root.xpath('//h2|//h3') if node.text_content().strip().casefold()=='transcript']
    if not headings: continue
    heading=headings[0]
    elements=[]
    for node in heading.itersiblings():
        if node.tag in ('h2','h3'): break
        elements.append(node)
    transcript='\n\n'.join(node.text_content().strip() for node in elements if node.text_content().strip())
    if len(transcript)<100: continue
    backup=path.with_suffix('.before_transcript.json')
    if not backup.exists(): backup.write_bytes(path.read_bytes())
    parts[0]['transcriptHtml']=transcript
    path.write_text(json.dumps(proposal,ensure_ascii=False,indent=2),encoding='utf-8')
    print(json.dumps({'title':title,'chars':len(transcript),'source':url},ensure_ascii=False))
