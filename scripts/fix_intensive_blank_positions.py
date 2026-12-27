"""Put learner input slots back at their source sentence positions."""

import fix_intensive_source_gap_templates as base


TEMPLATES = {
    "TST-000206": (
        "Plants may send messages via their [[1]] according to Ariel Novoplansky of Ben-Gurion University in Israel.\n"
        "In one study, Novoplansky’s team planted rows of garden peas, and created conditions like a [[2]] around the first plant in each row.\n"
        "Research at the University of Aberdeen in Scotland, meanwhile, has focused on the networks of [[3]] which connect the plants beneath the soil.\n"
        "Experiments involving broad bean plants and plant-eating insects called [[4]] have also produced some interesting results."
    ),
    "TST-000218": (
        "Bilingual children acquire the [[1]] to converse in the majority language remarkably quickly.\n"
        "The fact that the mother tongue can disappear at a similar [[2]] is less well understood.\n"
        "This phenomenon depends to a certain extent on the proportion of people with the same linguistic background that have settled in a particular [[3]].\n"
        "If this is limited, children are likely to lose the active use of their mother tongue, and thus no longer employ it even with [[4]], although they may still understand it.\n"
        "It follows that teenage children in these circumstances experience a sense of [[5]] in relation to all aspects of their lives."
    ),
    "TST-000228": (
        "Everett believes that a group's language is a product of their [[1]] and thus language is infinitely varied.\n"
        "During the time he spent living among them, he observed that the Pirahã only place value on the [[2]]\n"
        "and have no [[3]] to describe completed events.\n"
        "Similarly, the types of names they use reflect the fact that they do not celebrate [[4]]."
    ),
    "TST-000272": (
        "Address: 14, [[1]] St Greenfield\n"
        "Mobile no: [[2]]\n"
        "Date required from: [[3]] September\n"
        "Length of time required: [[4]] weeks\n"
        "House features: - it has a new [[5]]\n"
        "- it is near a station\n"
        "- there is a room for the housesitter's [[6]]\n"
        "Special duties required: water the [[7]]\n"
        "Housesitter requirements:\n"
        "- the house is large so a [[8]] is preferred\n"
        "- no [[9]] allowed\n"
        "- would like a check carried out by the [[10]]"
    ),
    "TST-000273": (
        "Damage deposit: £[[1]] (for drivers of 21 - 25)\n"
        "No charge for an [[2]] driver\n"
        "An [[3]] driving licence is acceptable\n"
        "All motorhomes have [[4]] gearboxes\n"
        "Customers' [[5]] are allowed\n"
        "All cooking facilities including a [[6]] and a microwave\n"
        "A [[7]] (new this year)\n"
        "A [[8]] rack\n"
        "Electricity: mains hook-up or can hire a [[9]]\n"
        "Nearest station: [[10]] (customers can be picked up from there)"
    ),
    "TST-000279": (
        "Context: need for anti-malarial products\n"
        "Figures relating to:\n"
        "- global incidence of the disease\n"
        "- impact on [[1]]\n"
        "Mosquito nets\n"
        "- history\n"
        "- [[2]]\n"
        "Production\n"
        "- information about [[3]]\n"
        "- profile of manufacturer with description of [[4]]\n"
        "- [[5]] (according to website)"
    ),
}

base.UPDATES = {
    code: {"group": {
        "TST-000206": "Questions 7-10", "TST-000218": "Questions 5–9",
        "TST-000228": "Questions 7–10", "TST-000272": "Questions 1–10",
        "TST-000273": "Questions 1-10", "TST-000279": "Questions 6–10",
    }[code], "template": template, "prompts": {}, "old_checks": {}}
    for code, template in TEMPLATES.items()
}

base.main()
