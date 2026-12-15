# Bible

A verse of the day and a Bible search, one page with two views, on port 8093.

- **Today**: the date picks one verse from about 2,750 that can stand alone, so everyone sees the
  same verse all day and any day can be shown again (`?date=2026-12-25`). With it: the verses
  around it, verses elsewhere that say something close, and the days before and after.
- **Search** (`?q=worry`): one box takes
  - a reference (`John 3:16`, `ps 23`, `1 cor 13:4-7`, `ii kings 4`): looked up;
  - words in quotes (`"still small voice"`): the verses with exactly those words;
  - anything else: searched by its words and by its meaning, in the King James wording and in
    today's English, and the lists merged. A story asked for by a name the text never uses
    ("the prodigal son") and the passages most turned to for a subject ("worry") come first.

Every result is the text itself. No model writes anything; one model only turns a question into
the vector it is searched by.

## Where the text is

Qdrant, collection `bible` (the cluster's Qdrant, `cluster.qdrant.rest-url`): one point per verse
(id 0 to 31,101 in Bible order) and one per passage (4 verses, a new one every 2, inside a
chapter), 45,771 points. Each has two vectors from Qwen3-Embedding-0.6B (1024 dimensions):
`kjv` (King James Version) and `web` (World English Bible). A verse's payload has both wordings
(`text`, `modern`, both with a full-text index) and, if it can be a verse of the day, its place
among those (`daily_no`).

`load/load_bible.py` fills it (its header says how to run it and where the two texts come from).
A run replaces the collection and writes `src/main/resources/bible/chapters.tsv`, the numbering
the app reads; the rules for a verse of the day are in that script (`is_daily`).

A question's vector comes from the reranker's `/embed` (`cluster.reranker.url`, loopback on
defiant), the same model. Without it a reference still works; a search answers 503.

## The lists (edit by hand)

- `src/main/resources/bible/names.tsv`: title, passage, names people type (`|` between them).
- `src/main/resources/bible/topics.tsv`: title, words that mean it (`|`), passages (`;`).

A line that points nowhere is logged at start-up and left out. One topic per search: the one
whose longest word or phrase is in the question.

## API

| | |
|---|---|
| `GET /api/today?date=2026-12-14` | that day's verse (no date: the server's today) |
| `GET /api/like?id=26136` | four verses close to that one, from elsewhere |
| `GET /api/search?q=...` | `kind` (`empty`, `reference`, `search`), `exact`, `hits` |

Errors are `{"error": "..."}`: 400 for what is not a date, 503 when Qdrant or the embedder can't
be reached.

## Build and run

```bash
./gradlew check      # Spotless, PMD, tests, coverage gates (Java and the page), ArchUnit
./gradlew bootRun    # http://localhost:8093
```

The page (`frontend/`, Vite) uses relative paths, so it also works under a path of another site.
Settings are `bible.*` in `application.properties`.

## Not done yet

Not in git, Forgejo or CI; no `deploy.sh`, launchd plist or `cluster.bible.port` in
`cluster.properties`; not on www.blantz.net.
