# Bible

![Bible: verse of the day, and search by reference, exact words or meaning, in the King James and World English texts](docs/banner.svg)

![The verse of the day, Isaiah 33:3, with four verses from elsewhere that say something close under it](docs/today.jpg)

A verse of the day and a Bible search, one page with two views, on port 8093.

**Try it: [www.blantz.net/verse](https://www.blantz.net/verse/)** for the verse of the day, **[www.blantz.net/bible](https://www.blantz.net/bible/)** for the search.

- **Today**: one verse a day, from about 2,750 that can stand alone. A `@Scheduled` job picks it
  once a day in the early hours (`bible.daily-cron`, 00:05 by the machine's clock) and the app
  keeps it until the next pick, so everyone sees the same verse all day. The date itself chooses
  the verse, so nothing is stored and any day can be shown again (`?date=2026-12-25`). With it:
  the verses around it, verses elsewhere that say something close, and the days before and after.
  After a restart, or a pick that failed, the first reader of the day has it picked.
- **Search** (`?q=worry`): one box takes
  - a reference (`John 3:16`, `ps 23`, `1 cor 13:4-7`, `ii kings 4`): looked up;
  - words in quotes (`"still small voice"`): the verses with exactly those words;
  - anything else: searched by its words and by its meaning, in the King James wording and in
    today's English, and the lists merged. A story asked for by a name the text never uses
    ("the prodigal son") and the passages most turned to for a subject ("worry") come first.

Every result is the text itself. No model writes anything; one model only turns a question into
the vector it is searched by.

![A search for worry: the chosen passages on worry come first, Matthew 6:25-34 and Philippians 4:6-7](docs/search.jpg)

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
defiant; from another machine, `mini2`, `bible.embed-url` is the reranker's LAN address and
`bible.embed-key` the key it wants: the file `reranker.api-key` in the secrets folder), the same
model. Without it a reference still works, and any other question is searched by its words
alone: the verses with the words as written, then those with every word, then the same in
today's English, each in the Bible's order, after the stories and passages the lists name. The
answer says so (`wordsOnly`) and the page shows a line over it.

The answers to the last 500 questions are kept for an hour (`bible.cache-size`,
`bible.cache-minutes`), so a question asked again, however spaced or capitalised, asks neither
the embedding service nor Qdrant. An answer by words alone is not kept. One address may search
30 times a minute (`bible.searches-per-minute`, app-commons' `AddressLimiter` on the address the
reverse proxy saw); a search from the machine itself is not counted.

## The lists (edit by hand)

- `src/main/resources/bible/names.tsv`: title, passage, names people type (`|` between them).
- `src/main/resources/bible/topics.tsv`: title, words that mean it (`|`), passages (`;`).

A line that points nowhere is logged at start-up and left out. One topic per search: the one
whose longest word or phrase is in the question.

## API

| | |
|---|---|
| `GET /api/today` | the verse of the day, as picked in the early hours |
| `GET /api/today?date=2026-12-14` | that day's verse |
| `GET /api/like?id=26136` | four verses close to that one, from elsewhere |
| `GET /api/search?q=...` | `kind` (`empty`, `reference`, `search`), `exact`, `hits`, `wordsOnly` |

Errors are `{"error": "..."}`: 400 for what is not a date, 429 for more searches in a minute than
one address may make, 503 when Qdrant can't be reached.

## Build and run

```bash
./gradlew check      # Spotless, PMD, tests, coverage gates (Java and the page), ArchUnit
./gradlew bootRun    # http://localhost:8093
```

The page (`frontend/`, Vite) uses relative paths, so it also works under a path of another site.
Settings are `bible.*` in `application.properties`.

## Deploy

A container on `mini2` since 2026-12-18 (cluster-build#56): `cluster-build/ops/container-deploy.sh bible`
checks, builds the image if it isn't in the registry, starts it and smoke-tests it
(`cluster-build/ops/smoke.sh bible`); `--rollback` goes back one image. Its stack is
`cluster-build/ops/containers/mini2/bible/compose.yml`. It used to run on defiant under launchd;
that service, its `deploy.sh` and its `deploy/` plist are gone.

## Under a path of another site

The page and its API use relative paths, so a reverse proxy can serve the app under any path
(`/bible/`) by passing that path on to `http://10.0.1.253:8093/`. `?q=` in the address
opens the search, so a link to `/bible/?q=` is a link to the search.

## Licence

This project is licensed under the GNU General Public License, version 3 or later (GPL-3.0-or-later). See [LICENSE](LICENSE).
