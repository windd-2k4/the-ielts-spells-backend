"""Read-only QA of all imported Intensive Reading and Listening drafts."""
import json
from pathlib import Path
import re
from collections import Counter
from import_intensive_lr_docs import DOCS,source_tabs,stable_id,title_for,skill_for
from repair_five_listening_drafts import connection
from stage_intensive_lr_structured import GAP_TYPES,SHARED_TYPES,plain_html,utf16_len

allowed={'MULTIPLE_CHOICE','MULTIPLE_ANSWERS','FILL_IN_BLANK','SHORT_ANSWER','TRUE_FALSE_NOT_GIVEN','YES_NO_NOT_GIVEN','MATCHING_HEADINGS','MATCHING_INFORMATION','MATCHING_FEATURES','MATCHING_SENTENCE_ENDINGS','SENTENCE_COMPLETION','SUMMARY_COMPLETION','NOTE_COMPLETION','TABLE_COMPLETION','FLOW_CHART_COMPLETION','DIAGRAM_LABELING'}
summary=Counter()
issues=[]
with connection() as conn:
    with conn.cursor() as cur:
        for tab in source_tabs():
            title=title_for(tab)
            skill=skill_for(tab)
            test_id=stable_id('test',DOCS[tab['doc']],tab['id'])
            cur.execute('select status,builder_content from tests where id=%s',(test_id,))
            row=cur.fetchone()
            if not row:
                issues.append((title,'test missing'));continue
            status,builder=row
            summary[status]+=1;summary[skill]+=1
            source=builder.get('sourceMaterial') or {}
            summary['screenshots']+=len(source.get('screenshots') or [])
            summary['diagrams']+=len(source.get('diagrams') or [])
            sections=builder.get('passages') if skill=='READING' else builder.get('parts')
            if not sections or len(sections)!=1:
                issues.append((title,'section count'));continue
            section=sections[0]
            if skill=='READING':
                body=plain_html(section.get('content') or '')
                if len(body.split())<500: issues.append((title,'passage under 500 words'))
                if re.search(r'(?i)\b(?:đáp án|giải thích|show answer)\b',body): issues.append((title,'solution in passage'))
            else:
                if not section.get('audio') and not section.get('audioAsset') and not section.get('audioUrl'):
                    if not any('audio' in key.lower() and section[key] for key in section): issues.append((title,'audio missing'))
                if section.get('transcriptHtml'): summary['transcripts']+=1
            groups=section.get('questionGroups') or []
            questions=[q for group in groups for q in group.get('questions') or []]
            summary['questions']+=len(questions)
            if skill=='LISTENING' and len(questions)!=10: issues.append((title,f'listening questions {len(questions)}'))
            if skill=='READING' and len(questions)<10: issues.append((title,f'reading questions {len(questions)}'))
            if [q.get('number') for q in questions]!=list(range(1,len(questions)+1)): issues.append((title,'numbering'))
            if len({q.get('id') for q in questions})!=len(questions): issues.append((title,'duplicate question ID'))
            for group in groups:
                kind=group.get('typeFormat')
                if kind not in allowed: issues.append((title,f'unsupported {kind}'))
                qs=group.get('questions') or []
                if not group.get('instructions'): issues.append((title,'group instructions missing'))
                if kind in GAP_TYPES:
                    slots=[int(n) for n in re.findall(r'\[\[(\d+)\]\]',group.get('gapFillTemplate') or '')]
                    if sorted(slots)!=list(range(1,len(qs)+1)): issues.append((title,f'gap slots {slots}'))
                shared_ids={o['id'] for o in group.get('sharedOptions') or []}
                for q in qs:
                    summary['answered']+=bool(q.get('correctAnswers'))
                    summary['explained']+=bool(q.get('explanation'))
                    summary['evidence']+=bool(q.get('evidenceQuote'))
                    if not q.get('correctAnswers') or not q.get('explanation') or not q.get('evidenceQuote'):
                        issues.append((title,f'incomplete q{q.get("number")}'))
                    if kind in {'MULTIPLE_CHOICE','MULTIPLE_ANSWERS'}:
                        option_ids={o['id'] for o in q.get('options') or []}
                        if not option_ids or any(a not in option_ids for a in q['correctAnswers']): issues.append((title,f'choice q{q["number"]}'))
                    if kind in SHARED_TYPES and any(a not in shared_ids for a in q['correctAnswers']): issues.append((title,f'matching q{q["number"]}'))
                    if skill=='READING':
                        spans=q.get('evidenceSpans') or []
                        if not spans: issues.append((title,f'no passage evidence q{q["number"]}'))
                        for span in spans:
                            start,end=span.get('start',-1),span.get('end',-1)
                            if not 0<=start<end<=utf16_len(body): issues.append((title,f'evidence offset q{q["number"]}'))
out={'summary':dict(summary),'issues':issues}
path=Path(__file__).resolve().parents[2]/'intensive_lr_draft_audit.json'
path.write_text(json.dumps(out,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps({'summary':out['summary'],'issueCount':len(issues),'firstIssues':issues[:30]},ensure_ascii=False))
