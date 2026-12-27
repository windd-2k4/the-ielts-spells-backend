"""Convert AI transcriptions to Test Builder drafts; never publish automatically."""
import html
from html.parser import HTMLParser
import json
from pathlib import Path
import re
from import_intensive_lr_docs import DOCS, source_tabs, stable_id, skill_for, title_for
from repair_five_listening_drafts import connection

BASE = Path(__file__).resolve().parents[2]
AUTHORED = BASE / 'intensive_lr_authored'
STAGED = BASE / 'intensive_lr_staged'
STAGED.mkdir(exist_ok=True)
GAP_TYPES = {'FILL_IN_BLANK','SENTENCE_COMPLETION','SUMMARY_COMPLETION','NOTE_COMPLETION',
             'TABLE_COMPLETION','FLOW_CHART_COMPLETION','DIAGRAM_LABELING'}
WORD_TYPES = GAP_TYPES | {'SHORT_ANSWER'}
SHARED_TYPES = {'MATCHING_HEADINGS','MATCHING_INFORMATION','MATCHING_FEATURES','MATCHING_SENTENCE_ENDINGS'}

class TextCollector(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.parts=[]
    def handle_data(self,data): self.parts.append(data)
    def text(self): return ''.join(self.parts)

def plain_html(value):
    parser=TextCollector(); parser.feed(value or ''); return parser.text()

def utf16_len(value): return len(value.encode('utf-16-le'))//2

def normalized(value): return re.sub(r'\s+',' ',value).strip().casefold()

def find_quote(text, quote):
    if not quote: return None
    start=text.find(quote)
    if start>=0: return start,start+len(quote),quote
    pattern=r'\s+'.join(re.escape(part) for part in quote.split())
    match=re.search(pattern,text,re.I)
    if match: return match.start(),match.end(),text[match.start():match.end()]
    words=quote.split()
    for width in (24,16,10,6):
        if len(words)<width: continue
        for offset in range(0,len(words)-width+1,max(1,width//3)):
            pattern=r'\s+'.join(re.escape(part) for part in words[offset:offset+width])
            match=re.search(pattern,text,re.I)
            if match: return match.start(),match.end(),text[match.start():match.end()]
    return None

def source_filename(title): return re.sub(r'[<>:"/\\|?*]','_',title)+'.json'

def gap_line(question,local_number):
    prompt=str(question.get('prompt') or '').strip()
    slot=f'[[{local_number}]]'
    patterns=[r'(?i)\[\s*blank\s*\]',r'_{3,}',r'\.{4,}',r'…+',r'(?i)\(\s*blank\s*\)']
    for pattern in patterns:
        new,count=re.subn(pattern,lambda _:slot,prompt,count=1)
        if count: return new
    source_no=question.get('sourceQuestionNo')
    if source_no is not None and str(source_no).isdigit() and int(source_no)>10:
        new,count=re.subn(r'(?<!\d)'+re.escape(str(source_no))+r'(?!\d)',lambda _:slot,prompt,count=1)
        if count: return new
    return prompt+' '+slot

def reading_html(title, value):
    value=str(value or '').strip()
    if re.search(r'<(?:p|div|section|article|h[1-6])\b',value,re.I): return value
    paragraphs=[part.strip() for part in re.split(r'\n\s*\n|\n(?=[A-H](?:[.)]\s|\s))',value) if part.strip()]
    if title=='R3_Multi-tasking and the brain' and len(paragraphs)==7:
        # The source has six named sections; its introduction spans two paragraphs.
        labels={0:'A',2:'B',3:'C',4:'D',5:'E',6:'F'}
        paragraphs=[f'{labels[i]}. {part}' if i in labels else part for i,part in enumerate(paragraphs)]
    return ''.join('<p>'+html.escape(part).replace('\n','<br>')+'</p>' for part in paragraphs)

def expected_count(tab):
    if skill_for(tab)=='LISTENING': return 10
    found=re.search(r'(?i)answer questions\s*1\s*[-–—]\s*(\d{1,2})',tab['text'][:1200])
    if found: return int(found.group(1))
    return None

def normalize_answer(answer): return re.sub(r'\s+',' ',str(answer)).strip()

def unique_answers(values):
    result=[];seen=set()
    for value in values:
        answer=normalize_answer(value)
        key=answer.casefold()
        if answer and key not in seen:
            result.append(answer);seen.add(key)
    return result

def stage(tab, old):
    title=title_for(tab)
    path=AUTHORED/source_filename(title)
    if not path.exists(): return None,{'title':title,'issue':'missing proposal'}
    proposal=json.loads(path.read_text(encoding='utf-8'))
    skill=skill_for(tab)
    sections=proposal.get('passages' if skill=='READING' else 'parts') or []
    if len(sections)!=1: return None,{'title':title,'issue':f'{len(sections)} sections'}
    section=sections[0]
    passage_content=reading_html(title,section.get('content') or '') if skill=='READING' else ''
    current=old['builder_content']
    result={**current}
    question_number=1
    groups=[]
    evidence_found=0
    evidence_total=0
    for group_index,raw_group in enumerate(section.get('questionGroups') or []):
        kind=raw_group.get('typeFormat') or 'FILL_IN_BLANK'
        if kind=='FORM_COMPLETION': kind='NOTE_COMPLETION'
        if kind=='TRUE_FALSE_NOT_GIVEN' and any(str(a).strip().upper() in {'YES','NO'} for q in raw_group.get('questions') or [] for a in q.get('correctAnswers') or []):
            kind='YES_NO_NOT_GIVEN'
        raw_questions=raw_group.get('questions') or []
        if not raw_questions: continue
        raw_shared=raw_group.get('sharedOptions') or []
        if kind=='MATCHING_INFORMATION' and not raw_shared:
            labels=re.findall(r'(?:^|\n)\s*([A-H])(?:[.)]\s|\s)',section.get('content') or '')
            answer_codes=[str(a).strip().upper() for q in raw_questions for a in q.get('correctAnswers') or []]
            labels += [code for code in answer_codes if re.fullmatch(r'[A-H]',code)]
            if labels:
                raw_shared=[{'code':chr(i),'text':'Paragraph '+chr(i)} for i in range(ord('A'),ord(max(labels))+1)]
        shared=[]
        for option_index,raw_option in enumerate(raw_shared):
            code=str(raw_option.get('code','')).strip()
            shared.append({'id':str(stable_id('shared',old['id'],group_index,option_index)),
                           'code':code,'text':str(raw_option.get('text','')).strip()})
        questions=[]
        word_count=re.search(r'(?i)choose\s+(two|three|four|five|six|\d+)\b',str(raw_group.get('instructions') or ''))
        number_words={'two':2,'three':3,'four':4,'five':5,'six':6}
        block_size=(number_words.get(word_count.group(1).lower(),int(word_count.group(1)) if word_count and word_count.group(1).isdigit() else 2) if word_count else 2) if kind=='MULTIPLE_ANSWERS' else 1
        if kind=='MULTIPLE_ANSWERS' and len(raw_questions)>1 and all(len(q.get('correctAnswers') or [])==1 for q in raw_questions) and len(raw_questions)==block_size:
            combined=[str(q['correctAnswers'][0]) for q in raw_questions]
            raw_questions=[{**q,'correctAnswers':combined} for q in raw_questions]
        group_first_number=question_number
        for raw in raw_questions:
            raw_options=raw.get('options') or []
            if kind=='MULTIPLE_ANSWERS' and not raw_options:
                raw_options=[{'label':o['code'],'text':o['text']} for o in (raw_group.get('sharedOptions') or [])]
            option_seed=(group_first_number+((question_number-group_first_number)//block_size)*block_size) if kind=='MULTIPLE_ANSWERS' else question_number
            options=[{'id':str(stable_id('option',old['id'],group_index,option_seed,i)),
                      'label':str(option.get('label','')).strip(),
                      'text':str(option.get('text','')).strip()} for i,option in enumerate(raw_options)]
            answer_values=unique_answers(raw.get('correctAnswers') or [])
            if kind in {'TRUE_FALSE_NOT_GIVEN','YES_NO_NOT_GIVEN'}:
                answer_values=[v.upper().replace(' ','_') for v in answer_values]
            if kind in {'MULTIPLE_CHOICE','MULTIPLE_ANSWERS'}:
                by_label={o['label'].casefold():o['id'] for o in options}
                answer_values=[by_label.get(v.casefold(),v) for v in answer_values]
            if kind in SHARED_TYPES:
                by_code={o['code'].casefold():o['id'] for o in shared}
                answer_values=[by_code.get(v.casefold(),v) for v in answer_values]
            acceptable=unique_answers(raw.get('acceptableAnswers') or [])
            if kind not in {'MULTIPLE_ANSWERS'} and len(answer_values)>1 and kind not in {'MULTIPLE_CHOICE'}:
                acceptable=unique_answers(answer_values[1:]+acceptable)
                answer_values=answer_values[:1]
            evidence=str(raw.get('evidenceQuote') or '').strip()
            explanation=str(raw.get('explanation') or '').strip()
            q={'id':str(stable_id('question',old['id'],question_number)),
               'number':question_number,'typeFormat':kind,
               'prompt':str(raw.get('prompt') or '').strip(),
               'options':options,'correctAnswers':answer_values,
               'acceptableAnswers':acceptable,'explanation':explanation,
               'evidenceQuote':evidence,'maxScore':1,
               'sourceQuestionNo':raw.get('sourceQuestionNo'),
               'isComplete':bool(answer_values and explanation and evidence),
               'hasError':not bool(answer_values and explanation and evidence)}
            if evidence:
                evidence_total+=1
                if skill=='READING':
                    passage_text=plain_html(passage_content)
                    found=find_quote(passage_text,evidence)
                    if found:
                        start,end,exact=found
                        q['evidenceSpans']=[{'id':str(stable_id('evidence',old['id'],question_number)),
                                             'mode':'DIRECT_QUOTE','start':utf16_len(passage_text[:start]),
                                             'end':utf16_len(passage_text[:end]),'quote':exact}]
                        evidence_found+=1
                else:
                    evidence_found+=1
            questions.append(q)
            question_number+=1
            if kind=='MULTIPLE_ANSWERS' and len(raw_questions)==1 and len(answer_values)==block_size:
                for _ in range(1,block_size):
                    sibling={**q,'id':str(stable_id('question',old['id'],question_number)),
                             'number':question_number}
                    questions.append(sibling)
                    question_number+=1
        if not questions: continue
        start=questions[0]['number']; end=questions[-1]['number']
        instructions=str(raw_group.get('instructions') or '').strip() or f'Answer questions {start}–{end}.'
        word_limit=str(raw_group.get('wordLimitRule') or '').strip()
        if kind in WORD_TYPES and not word_limit:
            word_limit=re.search(r'(?i)(NO MORE THAN [^.;\n]+|ONE WORD ONLY|ONE WORD AND/OR A NUMBER)',instructions)
            word_limit=word_limit.group(1) if word_limit else 'NO MORE THAN TWO WORDS'
        group={'id':str(stable_id('group',old['id'],group_index)),
               'title':str(raw_group.get('title') or f'Questions {start}–{end}').strip(),
               'titleMode':'CUSTOM','startQuestionNo':start,'endQuestionNo':end,
               'typeFormat':kind,'instructions':instructions,'wordLimitRule':word_limit,
               'answerSource':'OPTION_BANK' if kind in SHARED_TYPES else 'PASSAGE',
               'requiredAnswerCount':block_size if kind=='MULTIPLE_ANSWERS' else None,
               'sharedOptions':shared,'allowOptionReused':len({a for q in questions for a in q['correctAnswers']})<sum(len(q['correctAnswers']) for q in questions) if kind in SHARED_TYPES else False,
               'questions':questions,'isCollapsed':False}
        if kind in GAP_TYPES:
            group['gapFillLayout']='LIST'
            group['gapFillTemplate']='\n'.join(gap_line(q,i) for i,q in enumerate(questions,1))
        if kind=='DIAGRAM_LABELING' and current['sourceMaterial'].get('diagrams'):
            group['illustration']=current['sourceMaterial']['diagrams'][0]
        groups.append(group)
    if skill=='READING':
        result['format']='PASSAGE_1'
        result['expectedQuestions']=question_number-1
        result['passages']=[{**current['passages'][0],'passageNo':1,
                             'title':section.get('title') or title,
                             'content':passage_content,
                             'questionGroups':groups}]
    else:
        result['format']='SECTION_1'
        result['sectionsPreset']='SECTION_1'
        result['parts']=[{**current['parts'][0],'partNo':1,
                          'title':section.get('title') or title,
                          'transcriptHtml':section.get('transcriptHtml') or '',
                          'questionGroups':groups}]
    all_questions=[q for g in groups for q in g['questions']]
    count_expected=expected_count(tab)
    issues=[]
    if count_expected and len(all_questions)!=count_expected: issues.append(f'count {len(all_questions)}/{count_expected}')
    missing=[q['number'] for q in all_questions if not q['correctAnswers'] or not q['explanation'] or not q['evidenceQuote']]
    if missing: issues.append(f'incomplete {missing}')
    if skill=='READING' and evidence_found<evidence_total: issues.append(f'evidence quotes linked {evidence_found}/{evidence_total}')
    for group in groups:
        if group['typeFormat'] in GAP_TYPES:
            slots=[int(value) for value in re.findall(r'\[\[(\d+)\]\]',group.get('gapFillTemplate') or '')]
            if sorted(slots)!=list(range(1,len(group['questions'])+1)):
                issues.append(f"gap positions {group['title']}: {slots}")
    if not all_questions: issues.append('no questions')
    return result,{'title':title,'skill':skill,'questions':len(all_questions),'expected':count_expected,
                   'groups':len(groups),'evidenceLinked':evidence_found,'evidenceTotal':evidence_total,
                   'issues':issues}

def main():
    report=[]
    with connection() as conn:
        with conn.cursor() as cur:
            for tab in source_tabs():
                test_id=stable_id('test',DOCS[tab['doc']],tab['id'])
                cur.execute('select id,builder_content from public.tests where id=%s',(test_id,))
                row=cur.fetchone()
                old={'id':str(row[0]),'builder_content':row[1]}
                staged,entry=stage(tab,old)
                report.append(entry)
                if staged:
                    path=STAGED/source_filename(title_for(tab))
                    path.write_text(json.dumps(staged,ensure_ascii=False,indent=2),encoding='utf-8')
    summary={'total':len(report),'ready':sum(not x.get('issues') and not x.get('issue') for x in report),
             'missing':sum(x.get('issue')=='missing proposal' for x in report),
             'issues':[x for x in report if x.get('issues') or x.get('issue')]}
    (STAGED/'report.json').write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf-8')
    print(json.dumps({'total':summary['total'],'ready':summary['ready'],'missing':summary['missing'],
                      'issueCount':len(summary['issues'])},ensure_ascii=False))

if __name__=='__main__': main()
