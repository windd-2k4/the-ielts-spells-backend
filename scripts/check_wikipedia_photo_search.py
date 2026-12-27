import requests

topics = ["bird migration", "hurricane", "multitasking brain", "sailing",
          "termite mound", "strawberry farm", "antikythera mechanism",
          "aboriginal art", "gastronomy snail", "paper manufacturing"]
session = requests.Session()
session.headers["User-Agent"] = "TheIELTSSpellsCoverCurator/1.0 (educational test bank)"
for topic in topics:
    result = session.get("https://en.wikipedia.org/w/api.php", params={
        "action": "query", "generator": "search", "gsrsearch": topic,
        "gsrlimit": 5, "prop": "pageimages", "pithumbsize": 960, "format": "json",
    }, timeout=25).json()
    pages = [page for page in result.get("query", {}).get("pages", {}).values() if page.get("pageimage")]
    files = "|".join("File:" + page["pageimage"] for page in pages)
    licenses = {}
    if files:
        info = session.get("https://commons.wikimedia.org/w/api.php", params={
            "action": "query", "titles": files, "prop": "imageinfo", "iiprop": "extmetadata",
            "format": "json",
        }, timeout=25).json()
        for page in info.get("query", {}).get("pages", {}).values():
            meta = (page.get("imageinfo") or [{}])[0].get("extmetadata", {})
            licenses[page["title"]] = meta.get("LicenseShortName", {}).get("value")
    print(topic, [(page["title"], licenses.get("File:" + page["pageimage"])) for page in pages])
