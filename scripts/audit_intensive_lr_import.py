import json
import re
from import_intensive_lr_docs import source_tabs, stable_id, DOCS, skill_for
from repair_five_listening_drafts import connection

tabs=source_tabs()
ids={stable_id('test',DOCS[t['doc']],t['id']) for t in tabs}
with connection() as c:
    with c.cursor() as q:
        q.execute('select id,title,primary_skill,status,catalog_collection,builder_content from public.tests')
        rows=q.fetchall()
        imports=[r for r in rows if r[0] in ids]
        others=[r for r in rows if r[0] not in ids]
        duplicate_titles=[(a[1],b[1],b[3],b[4]) for a in imports for b in others if a[2]==b[2] and a[1].casefold()==b[1].casefold()]
        q.execute("""select count(*) filter (where mime_type like 'audio/%'),count(*) filter (where mime_type like 'image/%')
                     from public.learning_resource_files where resource_id in
                     (select id from public.learning_resources where code like 'RES-ILR-%')""")
        media=q.fetchone()
        screenshot_count=sum(len(r[5].get('sourceMaterial',{}).get('screenshots',[])) for r in imports)
        diagram_count=sum(len(r[5].get('sourceMaterial',{}).get('diagrams',[])) for r in imports)
        image_group_count=sum(len((r[5].get('passages') or r[5].get('parts') or [{}])[0].get('questionGroups',[])) for r in imports)
        listening_audio_count=sum(bool(r[5].get('parts',[{}])[0].get('audioUrl')) for r in imports if r[2]=='LISTENING')
        missing_text=[r[1] for r in imports if not r[5].get('sourceMaterial',{}).get('answerExplanationEvidenceText')]
        invalid_titles=[r[1] for r in imports if not re.match(r'^[RL]\d+_',r[1])]
        leaked_solutions=[r[1] for r in imports if (r[5].get('passages') or r[5].get('parts'))[0].get(
            'content' if r[2]=='READING' else 'transcriptHtml')]
print(json.dumps({'imported':len(imports),'reading':sum(r[2]=='READING' for r in imports),
                  'listening':sum(r[2]=='LISTENING' for r in imports),
                  'statuses':sorted(set(r[3] for r in imports)),'collections':sorted(set(r[4] for r in imports)),
                  'duplicateTitlesOutsideImport':duplicate_titles,'newMedia':media,
                  'screenshots':screenshot_count,'diagrams':diagram_count,'imageGroups':image_group_count,
                  'listeningAudio':listening_audio_count,'missingAnswerText':missing_text,
                  'invalidTitles':invalid_titles,'textInPassageOrTranscript':leaked_solutions},ensure_ascii=False))
