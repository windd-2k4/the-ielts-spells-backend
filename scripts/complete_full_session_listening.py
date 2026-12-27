"""Complete the nine published Session 1–2 Listening sections to ten questions.

Builds corrected authoring documents locally. --apply uses the normal revision,
validation and publish API lifecycle against a running backend.
"""

import argparse
import copy
import json
import string
import uuid
from pathlib import Path

from import_source_listening_details import clean_text
from publish_session_1_2_tests import BASE, authorized_session
from repair_five_listening_drafts import connection


ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "data" / "source-listening-details"


def uid(prefix):
    return f"{prefix}-{uuid.uuid4()}"


def source_explanation(file, index):
    data = json.loads((SOURCE / f"{file}.json").read_text(encoding="utf-8"))
    return clean_text(data["explanations"][index]["html"])


def answer_explanation(file, number):
    rows = json.loads((SOURCE / f"{file}_answers.json").read_text(encoding="utf-8"))["rows"]
    row = next(row for row in rows if row[0] == f"Q{number}")
    return f"Evidence: {row[2]}\n{row[3]}"


def options(texts):
    return [{"id": uid("option"), "text": text, "label": string.ascii_uppercase[i]}
            for i, text in enumerate(texts)]


def question(number, prompt, texts, answer, explanation, kind="MULTIPLE_CHOICE"):
    choices = options(texts)
    answers = answer if isinstance(answer, list) else [answer]
    return {
        "id": uid("question"), "number": number, "prompt": prompt,
        "options": choices, "hasError": False, "isComplete": True,
        "typeFormat": kind, "explanation": explanation, "teacherNote": "",
        "correctAnswers": [choices[string.ascii_uppercase.index(letter)]["id"] for letter in answers],
        "acceptableAnswers": [],
    }


def group(start, end, kind, instructions, questions, title=None, shared=None):
    return {
        "id": uid("group"), "title": title or f"Questions {start}–{end}",
        "questions": questions, "titleMode": "CUSTOM", "typeFormat": kind,
        "isCollapsed": False, "answerSource": "OPTION_BANK" if shared else "PASSAGE",
        "instructions": instructions, "endQuestionNo": end,
        "gapFillLayout": "PARAGRAPH", "sharedOptions": shared or [],
        "wordLimitRule": None, "startQuestionNo": start,
        "allowOptionReused": False, "questionTimestamps": {},
        "requiredAnswerCount": None, "questionEvidenceQuotes": {},
        "questionReviewTimestamps": {},
    }


def mc_group(rows, file=None, first_index=0, custom_explanations=None):
    qs = []
    for i, (prompt, choices, answer) in enumerate(rows):
        explanation = (custom_explanations[i] if custom_explanations else
                       source_explanation(file, first_index + i))
        if len(explanation) < 20:
            raise RuntimeError(f"Missing source explanation for {file} question {i+1}")
        qs.append(question(i + 1, prompt, choices, answer, explanation))
    return group(1, len(qs), "MULTIPLE_CHOICE", "Choose the correct answer, A, B or C.", qs)


def multi_group(start, prompt, choices, answers, explanation):
    qs = [question(n, prompt, choices, answers, explanation, "MULTIPLE_ANSWERS")
          for n in (start, start + 1)]
    return group(start, start + 1, "MULTIPLE_ANSWERS", "Choose TWO correct answers.", qs)


def matching_group(prompts, choices, answers, explanations, heading):
    shared = [{"id": uid("shared-option"), "code": string.ascii_uppercase[i], "text": text}
              for i, text in enumerate(choices)]
    qs = []
    for i, (prompt, letter, explanation) in enumerate(zip(prompts, answers, explanations)):
        option = next(option for option in shared if option["code"] == letter)
        qs.append({
            "id": uid("question"), "number": i + 1, "prompt": prompt,
            "options": [], "hasError": False, "isComplete": True,
            "typeFormat": "MATCHING_FEATURES", "explanation": explanation,
            "teacherNote": "", "correctAnswers": [option["id"]],
            "acceptableAnswers": [],
        })
    return group(1, len(qs), "MATCHING_FEATURES",
                 "Match each item with the correct characteristic, A–" + string.ascii_uppercase[len(choices)-1] + ".",
                 qs, title=heading, shared=shared)


def shift_existing(part, offset):
    for old in part["questionGroups"]:
        old["startQuestionNo"] += offset
        old["endQuestionNo"] += offset
        old["title"] = f"Questions {old['startQuestionNo']}–{old['endQuestionNo']}"
        for item in old["questions"]:
            item["number"] += offset


def special_explanation(evidence, answer, label):
    return f"Evidence: {evidence}\nThe recording identifies {label}. Therefore the answer is {answer}."


def complete(title, builder):
    part = builder["parts"][0]
    groups = part["questionGroups"]
    if title == "A tour guide from Travel-lite Travel Agency":
        labels = ["Sheepfold", "Brown Mare", "Doris", "Lodge Estate", "Aurden", "Eastlake"]
        letters = ["I", "H", "B", "E", "D", "F"]
        evidence = [
            "climbing to the top of the mountain", "beautiful roses in Mother Nature",
            "animals and plants are protected", "children can watch the baby deer",
            "ancient town ... not much of the original buildings left", "arrival of Canada geese",
        ]
        choices = ["farming life in the past", "nature reserve", "canoes", "old ruins",
                   "newly born deer", "birds", "waterfalls", "wild flowers", "hills"]
        new = matching_group(labels, choices, letters,
                             [special_explanation(evidence[i], letters[i], choices[string.ascii_uppercase.index(letters[i])]) for i in range(6)],
                             "Questions 1–6: Tourist attractions")
        shift_existing(part, 6)
        groups.insert(0, new)
    elif title == "Bankside Cultural Complex":
        dinosaur = multi_group(1, "Which TWO things can visitors do at the new Dinosaur Exhibition?",
                               ["climb on some of the models", "stay overnight near the dinosaurs",
                                "help to make a model of a dinosaur", "be in a movie with dinosaurs",
                                "watch some of the models moving"], ["B", "D"], source_explanation("bankside", 0))
        art = multi_group(3, "Which TWO things can visitors do in the International Art Exhibition?",
                          ["take pictures of the works of art", "vote for their favourite artwork",
                           "buy some of the works of art", "see a range of sculptures",
                           "talk to one of the artists"], ["A", "C"], source_explanation("bankside", 1))
        shift_existing(part, 4)
        groups[:0] = [dinosaur, art]
    elif title == "Forest Lake Campsite":
        groups.extend([
            multi_group(7, "Which TWO items is it recommended that campers bring?",
                        ["earplugs", "sunscreen", "swimming toy", "torch", "boots"],
                        ["A", "E"], source_explanation("forest", 6)),
            multi_group(9, "Which TWO are the most popular concert items?",
                        ["acting", "dancing", "poetry recital", "singing", "storytelling"],
                        ["B", "D"], source_explanation("forest", 7)),
        ])
    elif title == "Information for Volunteers at Clifton Bird Park":
        rows = [
            ("The speaker stresses the importance to Clifton Bird Park of", ["birds that are now endangered.", "birds from all over the world.", "birds that are common in the local area."], "A"),
            ("People who volunteer to help with gardening at the park", ["must work at weekends.", "need to come at least once a month.", "will only be required in the busy season."], "B"),
            ("According to the speaker, who would be the ideal gardening volunteer?", ["someone who can work independently", "someone who is willing to work in any weather", "someone who knows a lot about plants"], "B"),
            ("Volunteer guides will mainly be working with", ["international visitors.", "local people from Clifton.", "school groups."], "A"),
            ("What is still required for the Maintenance Day at the bird park?", ["food and drink", "transport", "tools"], "B"),
        ]
        shift_existing(part, 5)
        groups.insert(0, mc_group(rows, "clifton"))
    elif title == "Linwood Apartment Complex":
        rows = [
            ("When was the first apartment complex completed?", ["1 year ago", "3 years ago", "5 years ago"], "A"),
            ("What does the manager say he enjoys most about the job?", ["resolving problems between residents", "dealing with financial matters", "organizing building maintenance"], "A"),
            ("Regarding restrictions in the complex, the manager says", ["only some types of flowers can be planted", "only the interiors of apartments can be painted", "only certain colors can be used on the walls"], "B"),
            ("What does the manager ask residents to do for the welcome party?", ["bring food", "prepare name tags", "decorate the hall"], "C"),
        ]
        shift_existing(part, 4)
        groups.insert(0, mc_group(rows, "linwood"))
    elif title == "Presentation on Foot Injuries among Sports Players":
        rows = [
            ("John and Kath's presentation plans are different in", ["the examples used.", "the order of information.", "the main points made."], "A"),
            ("What do the students agree about the anatomy section of their presentation?", ["It would be better if Kath spoke about it.", "It should be kept quite short.", "It should be based on information from the internet."], "B"),
            ("What do the students agree to include in the last section?", ["visuals of injuries", "demonstrations of treatment", "interviews with patients"], "B"),
            ("What is said about the different types of heel injury?", ["Diagnosis is straightforward.", "They are expensive to treat.", "Some are more serious than others."], "C"),
            ("On the subject of causes of heel injuries, the students agree to", ["focus on a single reason.", "reject certain approaches.", "use a source written by their professor."], "A"),
            ("What does Kath say about stretching as a treatment?", ["It is potentially risky.", "It is commonly confused with strengthening.", "It is the least effective part of treatment."], "A"),
        ]
        details = [answer_explanation("foot", n) for n in range(21, 27)]
        shift_existing(part, 6)
        groups.insert(0, mc_group(rows, custom_explanations=details))
        part["partNo"] = 3
        part["title"] = "Listening Part 3"
        builder["format"] = "SECTION_3"
        builder["sectionsPreset"] = "SECTION_3"
    elif title == "Sports Information for Parents":
        rows = [
            ("The school is looking for new team coaches and managers because", ["the overall interest in sport has grown.", "certain parents have given up these roles.", "new types of sport are being introduced."], "B"),
            ("What does the speaker say is the most important thing a coach needs?", ["confidence about the rules of a particular sport", "the ability to make children enthusiastic about a sport", "commitment to training the team for a full season"], "B"),
            ("For parents who would like to coach rugby, one requirement is that they", ["attend an upcoming registration event.", "can commit to two coaching sessions per week.", "have their own child in the team."], "A"),
            ("In order to get a netball uniform, parents will need to", ["pay a deposit at school.", "ask the team manager for one.", "visit the recommended local sports store."], "A"),
        ]
        evidence = [
            "some of those parents now have other commitments",
            "Are you the kind of person that can motivate kids and make the game seem exciting?",
            "you'll need to go along to an important day that's coming up",
            "parents must hire one from the school secretary for $15, which gets refunded at the end of the season",
        ]
        details = [special_explanation(evidence[i], rows[i][2], rows[i][1][string.ascii_uppercase.index(rows[i][2])]) for i in range(4)]
        shift_existing(part, 4)
        groups.insert(0, mc_group(rows, custom_explanations=details))
    elif title == "Starting work at Hollies supermarket":
        rows = [
            ("The supervisor starts her talk by explaining that employees have to", ["be aware of the importance of teamwork.", "be flexible in terms of their availability.", "be capable of lifting heavy loads."], "B"),
            ("The supervisor says that when the supermarket is very busy, employees must", ["decide for themselves what needs doing.", "postpone their scheduled break.", "report minor accidents quickly."], "A"),
            ("The supervisor explains that when employees have a positive attitude, it", ["helps everyone in the supermarket to relax.", "encourages customers to spend more.", "improves work effectiveness."], "C"),
            ("The supervisor says it is essential to stay calm when a customer", ["reports an employee to the manager.", "delays other shoppers.", "refuses to wait their turn."], "B"),
        ]
        shift_existing(part, 4)
        groups.insert(0, mc_group(rows, "hollies"))
    elif title == "Vacuum cleaner":
        labels = ["Puffing Billy", "Hoover", "Electrolux Model V", "Electrolux Triple X", "Kirby"]
        letters = ["D", "F", "B", "G", "A"]
        choices = ["not available in shops", "specially designed to be easy to move",
                   "as large as a horse", "used two different sources of power",
                   "designed by a businessman", "named after a person other than the inventor",
                   "associated with a style of building"]
        new = matching_group(labels, choices, letters,
                             [answer_explanation("vacuum", n) for n in range(16, 21)],
                             "Questions 6–10: Vacuum cleaner characteristics")
        for i, item in enumerate(new["questions"]):
            item["number"] = 6 + i
        new["startQuestionNo"] = 6
        new["endQuestionNo"] = 10
        groups.append(new)
    else:
        raise RuntimeError(f"Unsupported title: {title}")

    numbers = [q["number"] for g in groups for q in g["questions"]]
    if numbers != list(range(1, 11)):
        raise RuntimeError(f"Question numbering failed for {title}: {numbers}")
    if any(len(q.get("explanation", "")) < 20 or not q.get("correctAnswers") for g in groups for q in g["questions"]):
        raise RuntimeError(f"Missing explanation or key: {title}")
    return builder


TITLES = [
    "A tour guide from Travel-lite Travel Agency", "Bankside Cultural Complex",
    "Forest Lake Campsite", "Information for Volunteers at Clifton Bird Park",
    "Linwood Apartment Complex", "Presentation on Foot Injuries among Sports Players",
    "Sports Information for Parents", "Starting work at Hollies supermarket", "Vacuum cleaner",
]


def request_ok(response):
    if response.status_code != 200:
        raise RuntimeError(f"HTTP {response.status_code}: {response.text[:600]}")
    return response.json()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--base", default=BASE)
    args = parser.parse_args()
    with connection() as db:
        with db.cursor() as cursor:
            cursor.execute("select id::text,title,status,builder_content from tests where title=any(%s) and status<>'ARCHIVED'", (TITLES,))
            rows = cursor.fetchall()
    if len(rows) != 9 or {row[1] for row in rows} != set(TITLES):
        raise RuntimeError("Expected exactly nine active incomplete tests")
    prepared = {}
    for test_id, title, status, original in rows:
        if status != "PUBLISHED":
            raise RuntimeError(f"Unexpected status for {title}: {status}")
        existing_count = sum(len(g["questions"]) for p in original["parts"] for g in p["questionGroups"])
        if existing_count == 10:
            print("ALREADY_COMPLETE", title, flush=True)
            continue
        updated = complete(title, copy.deepcopy(original))
        prepared[title] = {"id": test_id, "builderContent": updated}
        print("PREPARED", title, "10/10", flush=True)
    output = ROOT / "data" / "session-1-2-full-listening-prepared-20261220.json"
    output.write_text(json.dumps(prepared, ensure_ascii=False, indent=2), encoding="utf-8")
    if not args.apply:
        print("PREVIEW_ONLY", output)
        return
    session = authorized_session("phong20040610a4@gmail.com")
    for title in TITLES:
        if title not in prepared:
            continue
        test_id = prepared[title]["id"]
        url = f"{args.base}/{test_id}"
        current = request_ok(session.get(url, timeout=30))
        revision = request_ok(session.post(url + "/revisions", json={"draftRevision": current["draftRevision"]}, timeout=40))
        payload = {
            "title": revision["title"], "description": revision["description"],
            "skill": revision["skill"], "testType": revision["testType"],
            "durationMinutes": revision["durationMinutes"], "version": revision["version"],
            "tags": revision["tags"], "builderContent": prepared[title]["builderContent"],
            "draftRevision": revision["draftRevision"], "collection": "INTENSIVE",
        }
        updated = request_ok(session.put(url, json=payload, timeout=60))
        validation = request_ok(session.get(url + "/validation", timeout=40))
        if not validation["publishable"]:
            raise RuntimeError(f"Validation blocked {title}: {validation['issues']}")
        published = request_ok(session.patch(url + "/status", json={"status": "PUBLISHED", "draftRevision": updated["draftRevision"]}, timeout=60))
        published_count = sum(len(g["questions"]) for p in published["builderContent"]["parts"] for g in p["questionGroups"])
        if published["status"] != "PUBLISHED" or published_count != 10:
            raise RuntimeError(f"Publication incomplete: {title}")
        print("PUBLISHED", title, published["publishedVersion"]["versionLabel"], flush=True)


if __name__ == "__main__":
    main()
