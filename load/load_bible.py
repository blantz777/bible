# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 Brian Lantz

"""Fills the Qdrant collection the bible app reads.

One point per verse (id 0..31,101 in Bible order) and one per passage (a window of 4 verses, a new
one every 2, inside one chapter; id 1,000,000 + its number). Each has two vectors from
Qwen3-Embedding-0.6B: "kjv" (King James wording) and "web" (World English Bible, today's English).

    HF_HUB_OFFLINE=1 ~/git/ai/reranker/.venv/bin/python load/load_bible.py --data load/data \\
        --qdrant http://10.0.0.254:6333 --api-key-file ~/.config/ai-secrets/qdrant.api-key

--data holds the two source texts:
    pg10.txt             King James Version, https://www.gutenberg.org/cache/epub/10/pg10.txt
    web/engwebp_vpl.txt  World English Bible, from https://ebible.org/Scriptures/engwebp_vpl.zip
Vectors are kept beside them (qwen-*.vec) and reused on the next run; without them the model is
loaded (sentence-transformers, as the reranker's Python has it) and embedding takes about 16 minutes.

The run replaces the collection (--collection, "bible") and writes the numbering the app needs,
chapters.tsv (--chapters-out): book, chapter, verses in it, id of its first verse.
"""
import argparse
import hashlib
import json
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path

import numpy as np

BOOKS = 66
DIM = 1024
WINDOW, STRIDE = 4, 2
PASSAGE_BASE = 1_000_000

# A verse that can stand alone as a verse of the day: from a book people quote, one full sentence
# of a readable length, not the middle of a story or a conversation, naming no people or places.
DAILY_BOOKS = {18, 19, 20, 22, 24, 32, 39, 40, 41, 42, 44, 45, 46, 47, 48, 49, 50, 51, 52, 53, 54,
               55, 57, 58, 59, 60, 61, 64}
WEAK_OPENINGS = {"and", "then", "now", "so", "saying", "moreover", "also", "wherefore", "therefore",
                 "neither", "nor", "or", "which", "who", "whom", "whose", "for", "but", "because",
                 "yet", "that", "howbeit", "notwithstanding", "nevertheless", "likewise", "these",
                 "this", "they", "their", "them", "he", "his", "him", "she", "it", "after", "thus"}
# A verse of the day is one to be glad of: a verse about the wicked and their end is true, and is
# found by the search, but is not what anyone opens the page for.
GRIM = re.compile(r"\b(wicked\w*|abhor\w*|destroy\w*|destruction|slay|slain|slew|kill\w*|curse[ds]?|"
                  r"cursing|whore\w*|harlot\w*|adulter\w*|fornicat\w*|damn\w*|hell|wrath|vengeance|"
                  r"blood\w*|plague\w*|dung|vomit|sodom\w*|uncircumcis\w*|concubine\w*|"
                  r"abomina\w*|perish\w*|devour\w*|desolat\w*|slaughter\w*|carcase\w*|leprosy|"
                  r"woe|hate[sd]?|hateth|hatred|drunk\w*|strange woman|ungodly|sinners?|fools?|"
                  r"transgressors?|enemies|enemy)\b", re.I)
NARRATION = re.compile(r"\b(begat|said unto|saith unto|answered|came to pass|spake|saying,|selah)\b", re.I)
HOLY_NAMES = {"God", "LORD", "Lord", "Jesus", "Christ", "Spirit", "Holy", "Ghost", "Father", "Son",
              "Saviour", "Almighty", "Most", "High", "One", "Israel", "Zion", "Jerusalem", "I", "O",
              "Amen", "Comforter", "Lamb", "Word", "Redeemer", "Creator", "King", "Thou", "Thy", "He",
              "His", "Him"}
NAME = re.compile(r"(?<=[a-z,;] )[A-Z][a-z]+")
# The World English Bible puts the close of Romans after 14:23; the King James has it at 16:25-27.
MOVED = {(44, 14, 24): (44, 16, 25), (44, 14, 25): (44, 16, 26), (44, 14, 26): (44, 16, 27)}


def parse_kjv(path):
    """[(book, chapter, verse, text)] from Project Gutenberg's text; a marker of 1:1 starts a book."""
    text = path.read_text(encoding="utf-8").replace("\r", "")
    start = text.index("\n", text.index("*** START OF THE PROJECT GUTENBERG")) + 1
    text = text[start:text.index("*** END OF THE PROJECT GUTENBERG")]
    verses, book, chapter, verse, begin = [], -1, 0, 0, None

    def add(chunk):
        gap = chunk.find("\n\n\n")  # what follows a run of empty lines is the next book's heading
        verses.append((book, chapter, verse, " ".join((chunk[:gap] if gap >= 0 else chunk).split())))

    for m in re.finditer(r"(\d+):(\d+)\s", text):
        c, v = int(m.group(1)), int(m.group(2))
        new_book = c == 1 and v == 1
        if not (new_book or (c == chapter and v == verse + 1) or (c == chapter + 1 and v == 1)):
            sys.exit(f"Unexpected marker {c}:{v} after {chapter}:{verse} in book {book}")
        if begin is not None:
            add(text[begin:m.start()])
        if new_book:
            book += 1
        chapter, verse, begin = c, v, m.end()
    add(text[begin:])
    if book != BOOKS - 1:
        sys.exit(f"Found {book + 1} books, expected {BOOKS}")
    return verses


def parse_web(path, ids):
    """{verse id: text} from ebible.org's verse-per-line file, matched by book, chapter and verse."""
    books, modern = {}, {}
    for line in path.read_text(encoding="utf-8").replace("﻿", "").splitlines():
        parts = line.strip().split(" ", 2)
        if len(parts) < 3 or not re.fullmatch(r"\d+:\d+", parts[1]):
            continue
        book = books.setdefault(parts[0], len(books))
        chapter, verse = (int(x) for x in parts[1].split(":"))
        key = MOVED.get((book, chapter, verse), (book, chapter, verse))
        if key in ids and parts[2].strip():
            modern[ids[key]] = parts[2].strip()
    if len(books) != BOOKS:
        sys.exit(f"World English Bible: {len(books)} books, expected {BOOKS}")
    return modern


def is_daily(book, text):
    words = re.findall(r"[a-z']+", text.lower())
    return (book in DAILY_BOOKS and 60 <= len(text) <= 230 and text[-1] in ".!?" and bool(words)
            and words[0].strip("'") not in WEAK_OPENINGS and not NARRATION.search(text)
            and not GRIM.search(text) and not any(n not in HOLY_NAMES for n in NAME.findall(text)))


def windows(verses):
    out, start = [], 0
    while start < len(verses):
        end = start
        while end + 1 < len(verses) and verses[end + 1][:2] == verses[start][:2]:
            end += 1
        i = start
        while True:
            last = min(i + WINDOW - 1, end)
            out.append((i, last))
            if last == end:
                break
            i += STRIDE
        start = end + 1
    return out


class Vectors:
    """Vectors of a list of texts: read from a file beside the sources, or embedded and written there."""

    def __init__(self, data):
        self.data, self.model = data, None

    def of(self, name, texts):
        path = self.data / name
        if path.exists() and path.stat().st_size == len(texts) * DIM * 4:
            return np.fromfile(path, dtype="<f4").reshape(len(texts), DIM)
        if self.model is None:
            from sentence_transformers import SentenceTransformer
            self.model = SentenceTransformer("Qwen/Qwen3-Embedding-0.6B", device="mps")
            self.model.max_seq_length = 256
        print(f"Embedding {len(texts)} texts for {name}", flush=True)
        out = np.zeros((len(texts), DIM), dtype="<f4")
        for i in range(0, len(texts), 1024):
            out[i:i + 1024] = self.model.encode(texts[i:i + 1024], batch_size=64, normalize_embeddings=True,
                                                show_progress_bar=False)
        out.tofile(path)
        return out


class Qdrant:
    def __init__(self, url, key, collection):
        self.base, self.key = f"{url.rstrip('/')}/collections/{collection}", key

    def call(self, method, path, body=None):
        headers = {"Content-Type": "application/json"}
        if self.key:
            headers["api-key"] = self.key
        data = None if body is None else json.dumps(body).encode()
        request = urllib.request.Request(self.base + path, data=data, method=method, headers=headers)
        with urllib.request.urlopen(request, timeout=120) as response:
            return json.load(response).get("result")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--data", type=Path, default=Path("load/data"))
    ap.add_argument("--qdrant", default="http://10.0.0.254:6333")
    ap.add_argument("--api-key-file", type=Path)
    ap.add_argument("--collection", default="bible")
    ap.add_argument("--chapters-out", type=Path, default=Path("src/main/resources/bible/chapters.tsv"))
    ap.add_argument("--dry-run", action="store_true", help="read and check everything, write nothing to Qdrant")
    args = ap.parse_args()

    verses = parse_kjv(args.data / "pg10.txt")
    ids = {v[:3]: i for i, v in enumerate(verses)}
    modern = parse_web(args.data / "web" / "engwebp_vpl.txt", ids)
    passages = windows(verses)
    kjv = [v[3] for v in verses]
    web = [modern.get(i, v[3]) for i, v in enumerate(verses)]  # no modern wording: its own
    daily = [i for i, v in enumerate(verses) if is_daily(v[0], v[3])]
    print(f"{len(verses)} verses ({len(modern)} with modern wording), {len(passages)} passages, "
          f"{len(daily)} fit for a verse of the day", flush=True)

    chapters = {}
    for i, (book, chapter, _, _) in enumerate(verses):
        first, count = chapters.get((book, chapter), (i, 0))
        chapters[(book, chapter)] = (first, count + 1)
    args.chapters_out.write_text("".join(f"{b}\t{c}\t{n}\t{first}\n" for (b, c), (first, n) in chapters.items()))
    digest = hashlib.sha256("\n".join(kjv).encode()).hexdigest()[:12]
    print(f"{len(chapters)} chapters written to {args.chapters_out}; text digest {digest}", flush=True)

    vectors = Vectors(args.data)

    def joined(texts):
        return [" ".join(texts[a:b + 1]) for a, b in passages]

    sets = {
        "verse": (vectors.of("qwen-verses.vec", kjv), vectors.of("qwen-web-verses.vec", web)),
        "passage": (vectors.of("qwen-passages.vec", joined(kjv)), vectors.of("qwen-web-passages.vec", joined(web))),
    }
    if args.dry_run:
        for i in daily[::max(1, len(daily) // 25)]:
            print(f"  {verses[i][0]}:{verses[i][1]}:{verses[i][2]}  {verses[i][3]}")
        return

    key = args.api_key_file.read_text().strip() if args.api_key_file else ""
    q = Qdrant(args.qdrant, key, args.collection)
    try:
        q.call("DELETE", "")
    except urllib.error.HTTPError as e:  # no such collection yet
        if e.code != 404:
            raise
    size = {"size": DIM, "distance": "Cosine"}
    q.call("PUT", "", {"vectors": {"kjv": size, "web": size}})

    daily_no = {i: n for n, i in enumerate(daily)}
    points = []
    for i, (book, chapter, verse, text) in enumerate(verses):
        payload = {"kind": "verse", "book": book, "chapter": chapter, "verse": verse, "text": text,
                   "modern": modern.get(i, "")}
        if i in daily_no:
            payload["daily_no"] = daily_no[i]
        points.append((i, payload, "verse", i))
    for n, (first, last) in enumerate(passages):
        points.append((PASSAGE_BASE + n, {"kind": "passage", "first": first, "last": last}, "passage", n))
    for start in range(0, len(points), 200):
        batch = [{"id": pid, "payload": payload,
                  "vector": {"kjv": sets[kind][0][row].tolist(), "web": sets[kind][1][row].tolist()}}
                 for pid, payload, kind, row in points[start:start + 200]]
        q.call("PUT", "/points?wait=true", {"points": batch})
        if start % 10000 == 0:
            print(f"{start} of {len(points)} points", flush=True)

    words = {"type": "text", "tokenizer": "word", "lowercase": True, "phrase_matching": True}
    for field, schema in (("kind", "keyword"), ("daily_no", "integer"), ("text", words), ("modern", words)):
        q.call("PUT", "/index?wait=true", {"field_name": field, "field_schema": schema})
    print(f"Loaded: {q.call('POST', '/points/count', {'exact': True})['count']} points", flush=True)


if __name__ == "__main__":
    main()
