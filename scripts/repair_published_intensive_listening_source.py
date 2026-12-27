"""Repair source-verified labels and selected note layouts in published Intensive Listening.

Default is a read-only dry run. --apply creates and validates a new version per test.
Existing attempts keep their original published version.
"""

import argparse
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
NOTE_LAYOUTS = {
    "TST-000264": ("Hospital gardens", """A recent survey found that gardens are important in the design of hospitals.

# 1984 Schwartz study
- looking at gardens may speed recovery from surgery and from [[1]]
- patients with views of nature recovered much faster than patients with views of a [[2]]

# European studies
- hospitals were a source of [[3]]

# Looking at nature
- can affect electrical activity in the body, especially the [[4]]
- can be beneficial to the [[5]] system

# 1995 Cooper and Bennett study
- research methods included analysis, observation and [[6]]
- gardens with a [[7]] were particularly popular

# 'Behavioural maps' studies
- showed gardens need areas for private conversation and flat paths
- easily moved [[8]]
- landscaping that attracts [[9]]
- middle-aged patients prefer peace and quiet
- elderly patients want to feel a part of [[10]]"""),
    "TST-000267": ("The world’s oldest mechanical computer: the Antikythera mechanism", """# Discovery
It was part of a ship’s [[1]], found in the sea near Antikythera, in Greece.
It was wrongly thought to be a piece of [[2]].
It was later found to be a mechanism that had broken into pieces.

# Equipment used for analysis of the mechanism
“Dome” - produces photographs which make the [[3]] clearer
“BladeRunner” - produces X-rays - originally used to identify [[4]] in engines

# Description
The mechanism consisted of:
- 30 or more gear wheels made of [[5]]
- models of the sun, moon and planets
- a framework made of [[6]]

# How the mechanism was used
The operator turned a [[7]] to move the gear wheels.
The sun, moon and planets could be moved into their correct positions for any date.
Most surprisingly, the mechanism could calculate when an [[8]] would occur.
It may have been used as a [[9]] when planning festivals.

# Later use of similar technology
13th – 14th centuries: used for making [[10]] in Western Europe."""),
    "TST-000258": ("Calotype photography in Britain and France", """# From Daguerreotype to Calotype
- Daguerreotype was the first commercial photographic process.
- Daguerreotype had a problem: the use of copper made it [[1]]
- William Talbot began looking for an alternative approach in the 1840s.
- Talbot was not originally a photographer but an artist who specialised in [[2]]
- Talbot used paper instead of copper.
- These calotype photographs were more [[3]] because they weren't so sharp.

# French Calotype
- In 1851, the first society for photographers was created.
- Gustave Le Gray became fascinated by calotype photography.
- He carried out experiments and produced the first [[4]] using a camera.
- He developed equipment that was easier to use outside the [[5]]
- Calotype became famous because Le Gray produced [[6]] about it.
- People thought photography was more reliable than drawing.
- It was used to record the work done on old [[7]]
- Photography was not 'art', according to [[8]]

# Summary
- Photography was thought of as a [[9]] so reflected the culture of the 1850s.
- The use of new materials, particularly [[10]], led to new techniques."""),
    "TST-000259": ("Crocodile Study", """# Background
- Type of crocodile studied: crocodiles found in salt water
- Location of study: Northern Territory, Australia
- Significance of study: unique because it was the first time a [[1]] had been used to track crocodiles

# Previous studies
- done using [[2]]
- stressful method, also unreliable due to loss of the [[3]]

Reasons for study: the management of crocodiles by the government may not be effective
# Research questions
- How far can crocodiles travel?
- How easily can crocodiles [[4]]?
Challenge: crocodiles are difficult to observe because they avoid [[5]]

# Details of study
- number of crocodiles involved: three
- method: crocodiles were measured and tagged, then relocated using a [[6]]
- monitoring: scientists got data from a transmitter located on the crocodile's [[7]]

# Results of study
- Each crocodile first stayed at the site for a few weeks, moving in a random way.
- Then it took the most [[8]] way home.

# Conclusions
- a change in policy is needed
- when travelling long distances, crocodiles may use
  i. their own senses and the position of the [[9]]
  ii. a similar system to [[10]]"""),
    "TST-000266": ("OFFICE DESIGN", """# Early 20th Century
- workers employed to do [[1]] were arranged in rows

# 1960s to present
Variations in design of open-plan offices:
- first, workers had individual [[2]]
- later, they had cubicles with high or low [[3]]
- nowadays, workers may have to [[4]] a work area

# Survey results
Attitudes of employees to open-plan designs:
- there is a lack of [[5]] and [[6]]
- they pose a risk to our [[7]] (staff records support this)
Attitudes of employers to open-plan designs:
- they significantly reduce rent and [[8]] costs
- they improve teamwork and communication
- they can make [[9]] staff easier
In reality, employees are unhappy and they are often distracted by the [[10]] in the office."""),
    "TST-000273": ("Coxhead Motorhomes", """Representative: Dave Sparrow
Model of motorhome recommended: 'Two berth end kitchen'
Cost £545 - £755 per week
Damage deposit: £[[1]] (for drivers of 21 - 25)
No charge for an [[2]] driver
An [[3]] driving licence is acceptable
All vehicles are under 30 months old
All motorhomes have [[4]] gearboxes
Customers' [[5]] are allowed

# Facilities
All cooking facilities including a [[6]] and a microwave
A [[7]] (new this year)
Satellite navigation system
A [[8]] rack
Electricity: mains hook-up or can hire a [[9]]

# Collection
Nearest station: [[10]] (customers can be picked up from there)"""),
    "TST-000274": ("Sailing Courses", """Example: There will be a Taster Day on 22nd June
# Two-day course
This covers basic techniques.
Children are always accompanied by their [[1]]
Cost: £[[2]]

# Five-day course
Cost: £125
Children can sail alone from the third day onwards.
Children can learn how to sail in different kinds of weather.
Children receive a [[3]] on the last day.

# Clothing
Children should wear warm clothes.
Children must wear [[4]]
Children are recommended to bring extra trousers which are [[5]]
Children are not allowed to wear [[6]]

# Additional information
Visitors can buy a [[7]] in the Marina Stores.
There is a free car park next to the [[8]]
Send the registration form two weeks before the course.
Remember to include the name of Jacob’s [[9]]
There is an optional form giving permission to take [[10]]"""),
    "TST-000290": ("ECONOMICS AND TRUST", """Trust relies on the stranger’s [[1]].
The understanding of trust can reduce [[2]].

# How to measure trust
- People’s ability of recognizing a person’s [[3]].
- Oxytocin will be released when [[4]] occurs.

# Experiments: two participants
- The first participant decides whether to lend the money or not.
- The second participant has no [[5]] to return the money.
- Trust involves a [[6]] – so it is conditional.
- If animals have [[7]] they will be seen to have oxytocin.

# Nash equilibrium
- Participants have no [[8]] that the other person would change his or her decision.
- People under stress have [[9]] levels of oxytocin.
- Oxytocin is a social [[10]]."""),
}
NOTE_TITLES = {
    "TST-000257": "Saffron",
    "TST-000261": "Impact of cars in Australia (1940s - 1990s)",
    "TST-000268": "WASHING MACHINE WARRANTY",
    "TST-000269": "CAMPSITES",
    "TST-000270": "ACCOMMODATION REQUEST",
    "TST-000271": "Bakewell Travel: Customer Booking Request Form",
    "TST-000272": "OZ HOUSESITTERS - HOME OWNER REGISTRATION FORM",
    "TST-000275": "Booking a residential workshop",
    "TST-000277": "SWIMMING LESSONS",
    "TST-000278": "Places to visit with children",
    "TST-000281": "The Music of Salvatore Sciarrino",
    "TST-000283": "Maori Middens",
    "TST-000284": "The Red Sea Urchin",
    "TST-000287": "GASTROPODS (SNAILS AND SLUGS)",
    "TST-000288": "Soundscapes",
    "TST-000289": "Introduction to Taxation",
    "TST-000292": "Campsite Reservation Form",
    "TST-000295": "Sea lion tracking study (Western Australia)",
    "TST-000297": "Building Work",
    "TST-000300": "Case Study: Chocozine’s difficult decision",
    "TST-000304": "HEALTH ON THE NIGHT SHIFT",
    "TST-000305": "ROOMS TO HIRE FOR PARTIES",
    "TST-000308": "Whale Shark Conservation Field Trip",
}


def source_section(builder):
    source = (builder.get("sourceMaterial") or {}).get("answerExplanationEvidenceText") or ""
    source = source[:1200]
    match = re.search(r"\[VOL[^\n]*?[-–]\s*SECTION\s*([1-4])", source, re.I)
    if match is None:
        match = re.search(r"(?m)^SECTION\s*([1-4])\s*$", source, re.I)
    return f"SECTION_{match[1]}" if match else None


def checked(response):
    response.raise_for_status()
    return response.json()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--code")
    parser.add_argument("--limit", type=int)
    args = parser.parse_args()
    with connection() as db, db.cursor() as cursor:
        cursor.execute(
            """select id::text,code from tests
               where status='PUBLISHED' and primary_skill='LISTENING'
                 and catalog_collection='INTENSIVE' order by code"""
        )
        rows = cursor.fetchall()
    session = authorized_session("phong20040610a4@gmail.com")
    changed = 0
    for test_id, code in rows:
        if args.code and code != args.code:
            continue
        endpoint = f"{API}/{test_id}"
        detail = checked(session.get(endpoint, timeout=45))
        assert detail["code"] == code and detail["status"] == "PUBLISHED"
        builder = detail["builderContent"]
        expected_format = source_section(builder)
        note = NOTE_LAYOUTS.get(code)
        note_title = NOTE_TITLES.get(code) if note is None else None
        if not expected_format and not note_title:
            continue
        group = None
        if note or note_title:
            parts = builder["parts"]
            assert len(parts) == 1 and len(parts[0]["questionGroups"]) == 1, code
            group = parts[0]["questionGroups"][0]
            assert group["typeFormat"] in ("NOTE_COMPLETION", "FORM_COMPLETION", "TABLE_COMPLETION"), code
            if note:
                assert [q["number"] for q in group["questions"]] == list(range(1, 11)), code
                assert [int(x) for x in re.findall(r"\[\[(\d+)\]\]", note[1])] == list(range(1, 11)), code
        needs_format = bool(expected_format and builder.get("format") != expected_format)
        needs_note = note and (group.get("gapFillTitle") != note[0]
                               or group.get("gapFillTemplate") != note[1]
                               or group.get("title") != "Questions 1–10")
        needs_title = note_title and group.get("gapFillTitle") != note_title
        if not (needs_format or needs_note or needs_title):
            continue
        changed += 1
        if not args.apply:
            print("READY", code, "format" if needs_format else "", "note" if needs_note else "", "title" if needs_title else "", flush=True)
            if args.limit and changed >= args.limit:
                break
            continue
        checked(session.post(endpoint + "/revisions",
                             json={"draftRevision": detail["draftRevision"]}, timeout=45))
        detail = checked(session.get(endpoint, timeout=45))
        builder = detail["builderContent"]
        if expected_format:
            builder["format"] = expected_format
        if note:
            group = builder["parts"][0]["questionGroups"][0]
            group["gapFillTitle"] = note[0]
            group["gapFillTemplate"] = note[1]
            group["title"] = "Questions 1–10"
        if note_title:
            builder["parts"][0]["questionGroups"][0]["gapFillTitle"] = note_title
        payload = {key: detail.get(key) for key in (
            "title", "description", "skill", "testType", "durationMinutes",
            "version", "tags", "draftRevision", "collection",
        )}
        payload["builderContent"] = builder
        detail = checked(session.put(endpoint, json=payload, timeout=60))
        validation = checked(session.get(endpoint + "/validation", timeout=45))
        if not validation["publishable"]:
            raise RuntimeError(f"{code}: {validation['issues']}")
        checked(session.patch(endpoint + "/status", json={
            "status": "PUBLISHED", "draftRevision": detail["draftRevision"],
        }, timeout=60))
        current = checked(session.get(endpoint, timeout=45))
        assert current["status"] == "PUBLISHED"
        if expected_format:
            assert current["builderContent"]["format"] == expected_format
        if note:
            assert current["builderContent"]["parts"][0]["questionGroups"][0]["gapFillTemplate"] == note[1]
        if note_title:
            assert current["builderContent"]["parts"][0]["questionGroups"][0]["gapFillTitle"] == note_title
        print("PUBLISHED", code, flush=True)
        if args.limit and changed >= args.limit:
            break
    print("CHANGED", changed, flush=True)


if __name__ == "__main__":
    main()
