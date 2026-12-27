import requests

titles = [
    "Sailing Courses", "Coins the first form of money", "Environmental Science Course",
    "Bridge to Brisbane Fun Run", "Termite Mounds", "Pigeons", "The Science of Shopping",
    "The Music of Salvatore Sciarrino", "Moving Office", "Crocodile Study",
]
session = requests.Session()
session.headers["User-Agent"] = "TheIELTSSpellsCoverCurator/1.0 (educational test bank)"
for title in titles:
    response = session.get("https://api.openverse.org/v1/images/",
                           params={"q": title, "license": "cc0", "page_size": 8}, timeout=30)
    response.raise_for_status()
    results = response.json().get("results", [])
    print(title, "=>", [(result["title"] or "")[:65] for result in results[:3]])
