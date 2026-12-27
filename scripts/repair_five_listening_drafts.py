"""Repair five incomplete Listening drafts from the supplied source material.

Run from the backend directory. Default is a dry run; --apply writes a JSON backup
and updates only the five matching DRAFT rows in one transaction.
"""
import argparse
import copy
import html
import json
import re
import uuid
from datetime import datetime
from pathlib import Path

import psycopg2
from psycopg2.extras import Json


TITLES = (
    "Bibliostack",
    "Information Day: Training courses for workers in the hospitality industry",
    "Plan of Community Centre",
    "Rivermead School: facilities open to the public",
    "Summer Sports Camp: talk to job applicants",
)
AUDIO = {
    "Bibliostack": "20000000-0000-0000-0000-000000000101",
    "Information Day: Training courses for workers in the hospitality industry": "20000000-0000-0000-0000-000000000106",
    "Plan of Community Centre": "20000000-0000-0000-0000-000000000105",
    "Rivermead School: facilities open to the public": "20000000-0000-0000-0000-000000000002",
    "Summer Sports Camp: talk to job applicants": "20000000-0000-0000-0000-000000000005",
}
MAPS = {
    "Bibliostack": ("40000000-0000-0000-0000-000000000001", "Bibliostack ground floor", "session2_bibliostack_map.png"),
    "Plan of Community Centre": ("40000000-0000-0000-0000-000000000005", "Plan of Community Centre", "session2_community_centre_map.png"),
    "Information Day: Training courses for workers in the hospitality industry": ("91c586ce-37e0-51b1-aeb4-1d417b0791e4", "Information Day college plan", "session2_listening_information_day.png"),
    "Rivermead School: facilities open to the public": ("6685e005-a819-4ce5-a22c-80d4157fbf06", "Rivermead School Campus", "rivermead_map.jpeg"),
}


def connection():
    env = {}
    for name in (".env", ".env.local"):
        for line in Path(name).read_text(encoding="utf-8", errors="replace").splitlines():
            if "=" in line and not line.lstrip().startswith("#"):
                key, value = line.split("=", 1)
                env[key.strip()] = value.strip().strip('"')
    match = re.match(r"jdbc:postgresql://([^/:?]+)(?::(\d+))?/([^?]+)", env["DATABASE_URL"])
    return psycopg2.connect(host=match[1], port=int(match[2] or 5432), dbname=match[3],
                            user=env["DATABASE_USERNAME"], password=env["DATABASE_PASSWORD"])


def new_id(prefix):
    return f"{prefix}-{uuid.uuid4()}"


def set_options(question, texts, answers):
    labels = "ABCDEFGHIJ"[:len(texts)]
    existing = {option["label"]: option for option in question.get("options", [])}
    options = []
    for label, value in zip(labels, texts):
        option = existing.get(label, {"id": new_id("option"), "label": label})
        option["text"] = value
        options.append(option)
    question["options"] = options
    question["correctAnswers"] = [next(option["id"] for option in options if option["label"] == label) for label in answers]
    question["explanation"] = ""
    question["hasError"] = False
    question["isComplete"] = True


def map_image(title):
    asset_id, alt, filename = MAPS[title]
    return {"assetId": asset_id, "altText": alt, "filename": filename,
            "fileUrl": f"/admin/library/files/{asset_id}/content"}


def setup_map(group, title, start, answers, prompts):
    group["title"] = f"Questions {start}–{start + len(answers) - 1}"
    group["startQuestionNo"] = start
    group["endQuestionNo"] = start + len(answers) - 1
    group["typeFormat"] = "DIAGRAM_LABELING"
    group["instructions"] = f"Label the map below. Choose the correct letter, A–{'H' if title == 'Bibliostack' else 'J'}, for each question."
    group["illustration"] = map_image(title)
    for number, question, answer, prompt in zip(range(start, start + len(answers)), group["questions"], answers, prompts):
        question["number"] = number
        question["prompt"] = prompt
        question["typeFormat"] = "DIAGRAM_LABELING"
        set_options(question, list("ABCDEFGH" if title == "Bibliostack" else "ABCDEFGHIJ"), [answer])


def paragraphs(text):
    return "".join(f"<p>{html.escape(piece.strip())}</p>" for piece in text.split("\n") if piece.strip())


def repair(title, builder, archived, plan_transcript):
    content = copy.deepcopy(builder)
    part = content["parts"][0]
    part["audioUrl"] = f"/admin/library/files/{AUDIO[title]}/content"
    part["audioFilename"] = title + ".mp3"
    content["audioMode"] = "PER_PART"
    groups = part["questionGroups"]

    if title.startswith("Rivermead"):
        part["transcriptHtml"] = archived["rivermead"]["parts"][0].get("transcriptHtml", "")
        groups[0]["instructions"] = "Choose the correct answer, A, B or C."
        group = copy.deepcopy(groups[0])
        group["id"] = new_id("group")
        group["titleMode"] = "CUSTOM"
        group["questions"] = []
        prompts = ["Theatre", "New car park", "Bus stop", "Sports hall", "Cafeteria", "Museum"]
        for number, prompt in enumerate(prompts, 5):
            question = copy.deepcopy(groups[0]["questions"][0])
            question["id"] = new_id("question")
            question["number"] = number
            question["prompt"] = prompt
            question["options"] = []
            group["questions"].append(question)
        setup_map(group, title, 5, "CEGHFB", prompts)
        groups.append(group)

    elif title.startswith("Summer"):
        mc = groups[0]["questions"]
        cases = [
            (["the general operation of the camp", "the children who attend", "the job responsibilities"], "A"),
            (["They like the fact that it is cheaper than other camps.", "They are pleased with the wide range of facilities on offer.", "They know their children will be looked after at the camp."], "C"),
            (["the number of international students", "the preparation for professional sports", "the inclusion of non-sports activities"], "B"),
            (["who would like to work in the office", "who have experience of cooking", "who young children can talk to"], "C"),
            (["artistic talents", "good camera equipment", "a qualification in photography"], "A"),
            (["Sports coaches earn the most.", "Kitchen staff work the longest hours.", "Cleaners work in the mornings and evenings."], "A"),
        ]
        for question, (options, answer) in zip(mc, cases):
            set_options(question, options, answer)
        for question in groups[1]["questions"]:
            set_options(question, ["a sports bag", "a T-shirt", "use of sports facilities", "meals", "internet access"], "BC")
        for question in groups[2]["questions"]:
            set_options(question, ["experience of working with children", "an ability to make decisions on their own", "a friendly personality", "relevant qualifications", "to be over a certain age"], "CE")
        part["transcriptHtml"] = paragraphs("""Welcome to this talk about the UK summer sports camp. I'm going to tell you about our summer sports camp for children and something about the children who come. Later on I'll tell you how to apply if you'd like to work with us this year.
Feel free to interrupt if there's anything you don't understand about the way the camp is administered, though please save questions about the work itself until the end. The camp offers courses for children aged 6 to 16, with a wide range of sports and activities. Our aim is a fun, safe experience.
Parents trust us and send their children summer after summer. We aren't the cheapest camp, but our caring and enthusiastic team brings them back. We have students from all over the country and offer arts and music as well as sports. We also provide special coaching for those who may make a career in their chosen sport.
We need people to teach activities and fill non-coaching roles. This summer we particularly need people to look after younger children, making sure they are happy and have someone to talk to. We have enough office staff. We also need a camera person with video and photography skills and creative abilities; we supply the equipment.
Daytime coaching roles pay the highest wages because of the sports skills and longer hours. Kitchen staff work breakfast and lunch or dinner. Cleaners work in the morning before activities start at 10 a.m.
All staff may use our facilities free of charge, including swimming and football. Internet access has a small charge and meals are discounted. Everyone receives a UK summer camp T-shirt to wear at work. Sports bags are available for a small fee.
Formal certificates are not required. Experience with children is an advantage but not essential. You should be sociable and enjoy meeting people. A supervisor is available for important decisions. Applicants must be at least 18 years old.""")

    elif title.startswith("Plan of Community"):
        for question in groups[0]["questions"]:
            set_options(question, ["a class list", "a face towel", "a name tag", "a shoe bag", "a water bottle"], "AD")
        for question in groups[1]["questions"]:
            set_options(question, ["costume making", "a musical show", "an informal dance", "a talk on dance history", "a dance test"], "CD")
        setup_map(groups[2], title, 5, "CEIFDB", ["shower room", "bunkroom", "games room", "reception", "medical centre", "store"])
        lines = []
        for line in plan_transcript.splitlines():
            line = re.sub(r"^\d\d:\d\d\s+[^:]+:\s*", "", line.strip())
            if line and not line.startswith("Part two") and not line.startswith("You will hear"):
                lines.append(line)
        part["transcriptHtml"] = paragraphs("\n".join(lines))

    elif title == "Bibliostack":
        setup_map(groups[0], title, 1, "CFDAH", ["seating area", "cushions", "computer bench", "cafe bar", "newspapers"])
        mc_group = copy.deepcopy(groups[0])
        mc_group["id"] = new_id("group")
        mc_group.pop("illustration", None)
        mc_group["title"] = "Questions 6–10"
        mc_group["typeFormat"] = "MULTIPLE_CHOICE"
        mc_group["instructions"] = "Choose the correct answer, A, B or C."
        mc_group["startQuestionNo"] = 6
        mc_group["endQuestionNo"] = 10
        mc_group["questions"] = []
        cases = [
            ("The bookshop aims to", ["sell as many books as possible.", "create an energetic environment.", "attract people to remain in the shop."], "C"),
            ("Children's books are located on the", ["ground floor.", "highest level.", "middle floors."], "B"),
            ("To allow parents to relax, the bookshop provides", ["floor staff to supervise children.", "a free nursery service.", "professional child care."], "C"),
            ("The aim of the regular book readings is", ["to sell more books.", "to bring authors together.", "to charge visitors for entry."], "A"),
            ("At the poetry workshop, participants were able to", ["have their work published.", "become professional poets.", "read their poems to an expert."], "C"),
        ]
        for number, (prompt, options, answer) in enumerate(cases, 6):
            question = copy.deepcopy(groups[0]["questions"][0])
            question["id"] = new_id("question")
            question["number"] = number
            question["prompt"] = prompt
            question["typeFormat"] = "MULTIPLE_CHOICE"
            question["options"] = []
            set_options(question, options, answer)
            mc_group["questions"].append(question)
        groups.append(mc_group)
        part["transcriptHtml"] = paragraphs("""Part two. You will hear the manager of a bookshop called Bibliostack talking to a group of young people about the way the bookshop is organised.
Good morning, everyone, and a big welcome to Bibliostack. Firstly, I'll explain the plan of the store to you. The building is on seven floors and is circular, as you can see, and we're here on the ground floor in its entrance hall. Right in the centre of this floor, but behind the bookshelf so you can't see it very well from here, is our main seating area, where people are encouraged to sit and read for as long as they like.
But they're under no pressure to buy what they're reading. That's not how we operate. And if you look to your immediate left, past the first double row of shelves, you'll see piles of coloured cushions in front of the window there. We provide those so that people can sit wherever they want. Lots of people like to sit close to the bookshelves, and if they want to sit on the floor there, we want them to be as comfortable as possible.
On your right, between the two larger bookshelves, you'll see the computer bench, where our visitors can search through our entire catalogue. We pride ourselves in being the largest bookshop in the country, so our sales assistants can't possibly know all the available titles. Although the room in front of you is dominated by the bookshelves, at the far end, just in front of the lift, you'll see that we provide a small cafe bar here too. And just to your right, there's a door to the cloakroom, where people can leave their coats. Then after that, there's a stand where we keep a selection of local and national newspapers. Customers are welcome to browse through them, and we also have some for sale. We really want people to feel as though they're browsing through books in the comfort of their own home.
Right, now I suggest we walk slowly up through the building, and I'll give you more information as we go. We're open 12 hours a day. We don't mind if people spend the whole day here, but leave without buying anything. Of course, we hope they'll buy something, but our purpose is to draw people in, to provide the kind of environment which makes them want to stay and read.
Look at how busy each floor is, but how quiet. You may be wondering whether there are any children in the building. We debated about locating children's books on the ground floor, or halfway up the building, like the third or fourth floor, but in the end we decided to put them on the very top level, and I can assure you it's not the least bit quiet up there.
Of course, many parents would prefer to spend time on other floors, and so we provide a supervised area for children under two in the basement, so parents can wander around the shop for a few hours and not worry. But they do have to pay for this service, because although we thought about using some of our own assistants, we decided to employ qualified nursery staff for parents' complete peace of mind.
Now, we're just passing the fiction section, and you've probably noticed a small crowd of people beginning to gather. That's because a well-known author is going to read from her latest novel. We try to hold events like this at least once or twice a week, and as you can imagine, they're very popular. We don't make a charge for people to attend, but we obviously hope that some of them will want to purchase the book after listening to part of it being read aloud.
Other events which are proving to be very popular are our workshops. Last week, we held a poetry workshop, and people came along with poems that they'd written. One of the country's best-known poets ran the workshop, and the participants read their poems aloud to him. He was kind and encouraging, and many people felt inspired by his advice. It's extremely difficult to earn your living as a professional poet, and even published poets have other jobs. Now, we're going to take a look at our section on audiobooks.""")

    elif title.startswith("Information Day"):
        map_group = groups[0]
        setup_map(map_group, title, 6, "JCBEF", ["Restaurant Service", "Kitchen Hands", "Porters, Cleaners, Dishwashers", "Receptionists", "Interview Skills"])
        mc_group = copy.deepcopy(map_group)
        mc_group["id"] = new_id("group")
        mc_group.pop("illustration", None)
        mc_group["title"] = "Questions 1–5"
        mc_group["typeFormat"] = "MULTIPLE_CHOICE"
        mc_group["instructions"] = "Choose the correct answer, A, B or C."
        mc_group["startQuestionNo"] = 1
        mc_group["endQuestionNo"] = 5
        cases = [
            ("What has the speaker enjoyed most about working in hospitality?", ["the range of jobs available", "the range of countries he has visited", "the range of people he has worked with"], "C"),
            ("What point does the speaker make about kitchen assistants?", ["the long hours will not suit everyone", "their work is sometimes quite boring", "the pay is not particularly good"], "A"),
            ("According to the speaker, which job is sometimes undervalued?", ["porter", "cleaner", "dishwasher"], "A"),
            ("Experience in reception may help employees", ["to learn foreign languages.", "to manage successfully situations.", "to get a better job eventually."], "C"),
            ("The speakers say that interview skills", ["are particularly important in hospitality.", "are easy to learn if you have some practice.", "are understood better now than in the past."], "B"),
        ]
        mc_group["questions"] = []
        for number, (prompt, options, answer) in enumerate(cases, 1):
            question = copy.deepcopy(map_group["questions"][0])
            question["id"] = new_id("question")
            question["number"] = number
            question["prompt"] = prompt
            question["typeFormat"] = "MULTIPLE_CHOICE"
            question["options"] = []
            set_options(question, options, answer)
            mc_group["questions"].append(question)
        groups.insert(0, mc_group)
        part["transcriptHtml"] = paragraphs("""Morning everyone. My name is John. I've worked in the hospitality industry for 20 years, here and all around the world. I've done it all: washing dishes in cafes, waiting tables and hotel work. I've been better at some of these roles than others. But what I've always loved is the incredible variety of workmates I've had over the years.
Today I want to introduce some of the training courses available here at the college. This morning there'll be short presentations about different hospitality jobs. This afternoon there'll be workshops where you can explore these ideas in more detail.
Your first presentation is on restaurant service. Another session focuses on kitchen assistants who help the cooks in the kitchen. This is a great way to learn cooking skills. There's an amazing number of traditional techniques to learn. You'd be surprised how many top chefs in expensive restaurants started out as kitchen assistants. But be warned: kitchen assistants arrive at work first and leave last, so think hard about whether you can cope with the commitment.
The session about porters, cleaners and dishwashers is popular. These positions are good for students because they require no experience. Dishwashers have to work late into the evening. A porter's role is more important than many people realise because guests' first impressions are formed by the staff they meet on arrival. Cleaners usually do shift work.
Another popular session looks at the receptionist's role. You have to deal with every part of the hotel, so reception work on your CV is often a good way of moving your career forward. It can be challenging, dealing with people from around the world. You have to be good at working under pressure already.
For any of these jobs you'll usually have an interview, so there's also a session on interview skills. For less skilled roles the interview will be quick, but for some jobs it's just as important as in other types of employment. The key to coming across well is the same today as it was 20 years ago, and these skills are not too difficult to develop with training and rehearsal.
This afternoon the workshops will be held in classrooms around the college. We're in the hall at the bottom of the plan. For restaurant service, go out of the hall, turn right, walk to the office and use the classroom immediately next door. For kitchen hands, cross the square to the block of two classrooms and use the one on the left. For porters, cleaners and dishwashers, find the long block on the northern side and use the classroom at its eastern end. For receptionists, turn right out of the hall, pass the office and head north between the two classroom blocks. The classroom is directly opposite the first-aid room on your left. The interview skills workshop is in the single large classroom on the western side of the square.""")
    return content


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--plan-transcript", type=Path, default=Path(r"C:\Users\msi gaming\.codex\attachments\9f9c38a9-d176-444d-8192-621ce8d5bbaa\Pasted text.txt"))
    args = parser.parse_args()
    with connection() as db:
        with db.cursor() as cursor:
            cursor.execute("SELECT id,title,status,draft_revision,builder_content FROM public.tests WHERE title = ANY(%s) FOR UPDATE", (list(TITLES),))
            rows = {row[1]: row for row in cursor.fetchall()}
            if set(rows) != set(TITLES) or any(row[2] != "DRAFT" for row in rows.values()):
                raise RuntimeError("Expected five DRAFT titles were not found")
            cursor.execute("SELECT title,builder_content FROM public.tests WHERE title LIKE 'PRACTICE 2. Rivermead School:%' AND status='ARCHIVED' LIMIT 1")
            source = cursor.fetchone()
            if not source:
                raise RuntimeError("Rivermead transcript source missing")
            archived = {"rivermead": source[1]}
            transcript = args.plan_transcript.read_text(encoding="utf-8")
            updates = {}
            for title, row in rows.items():
                updated = repair(title, row[4], archived, transcript)
                numbers = [q["number"] for group in updated["parts"][0]["questionGroups"] for q in group["questions"]]
                expected = list(range(1, 11))
                if numbers != expected:
                    raise RuntimeError(f"Unexpected question sequence for {title}: {numbers}")
                for group in updated["parts"][0]["questionGroups"]:
                    for question in group["questions"]:
                        ids = {option["id"] for option in question["options"]}
                        if not set(question["correctAnswers"]).issubset(ids):
                            raise RuntimeError(f"Invalid answer reference: {title} question {question['number']}")
                updates[title] = updated
                print(f"{title}: {len(numbers)} questions; audio attached; {sum(bool(g.get('illustration')) for g in updated['parts'][0]['questionGroups'])} map")
            if not args.apply:
                db.rollback()
                print("Dry run only. Pass --apply to save.")
                return
            backup = Path("data") / f"listening-draft-backup-{datetime.now().strftime('%Y%m%d-%H%M%S')}.json"
            backup.write_text(json.dumps([{"id": str(r[0]), "title": t, "revision": r[3], "builderContent": r[4]} for t, r in rows.items()], ensure_ascii=False, indent=2), encoding="utf-8")
            for title, row in rows.items():
                cursor.execute("UPDATE public.tests SET builder_content=%s, draft_revision=draft_revision+1, updated_at=now() WHERE id=%s AND status='DRAFT' AND draft_revision=%s", (Json(updates[title]), row[0], row[3]))
                if cursor.rowcount != 1:
                    raise RuntimeError(f"Concurrent change: {title}")
            db.commit()
            print(f"Updated 5 drafts. Backup: {backup}")


if __name__ == "__main__":
    main()
