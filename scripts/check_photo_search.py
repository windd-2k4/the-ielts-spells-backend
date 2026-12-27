import json
from html.parser import HTMLParser
from urllib.parse import urlsplit

import requests


class ImageResults(HTMLParser):
    def __init__(self):
        super().__init__()
        self.results = []

    def handle_starttag(self, tag, attrs):
        values = dict(attrs)
        if tag == "a" and "iusc" in values.get("class", "").split() and values.get("m"):
            try:
                self.results.append(json.loads(values["m"]))
            except ValueError:
                pass


for query in ("bird", "sailing", "termite", "hurricane", "brain", "factory"):
    response = requests.get("https://www.bing.com/images/search",
                            params={"q": query}, headers={"User-Agent": "Mozilla/5.0"}, timeout=25)
    parser = ImageResults()
    parser.feed(response.text)
    candidates = [item for item in parser.results if urlsplit(item.get("murl", "")).netloc
                  in ("cdn.pixabay.com", "images.unsplash.com")]
    print(query, len(parser.results), "usable", len(candidates),
          [(str(item.get("t", ""))[:45].encode("ascii", "replace").decode(),
            urlsplit(item.get("murl", "")).netloc) for item in candidates[:3]])
