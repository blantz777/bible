/*
 * Copyright (C) 2026 Brian Lantz
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 * PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/>.
 */
package net.blantz.bible;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.LongSupplier;
import net.blantz.bible.Canon.Lookup;
import net.blantz.bible.Canon.Range;
import net.blantz.bible.Lists.Named;
import net.blantz.bible.Lists.Topic;
import net.blantz.bible.QdrantClient.Found;
import net.blantz.bible.QdrantClient.Verse;
import net.blantz.bible.QdrantClient.Wording;
import net.blantz.bible.Views.Hit;
import net.blantz.bible.Views.Line;
import net.blantz.bible.Views.Search;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * The search. One box takes three kinds of question:
 *
 * <ul>
 *   <li>a reference ("John 3:16", "ps 23") is looked up;
 *   <li>words in quotes are found exactly;
 *   <li>anything else is searched by its words and by its meaning, in the King James wording and in
 *       today's English, and the lists are merged. A story asked for by name and a subject's chosen
 *       passages ({@link Lists}) come before what the search itself finds.
 * </ul>
 *
 * Every result is the text itself: no model writes anything.
 *
 * <p>A question's meaning needs the embedding service. Without it the question is still searched by
 * its words ({@link Search#wordsOnly}). The answers to recent questions are kept ({@link Recent}),
 * so a question asked again asks neither the embedding service nor Qdrant; an answer by words alone
 * is not kept, so the whole one is had as soon as the service is back.
 */
@Service
public class SearchService {

  /** How many points each search of a question asks Qdrant for. */
  static final int EACH = 40;

  /** How many places a search shows, besides a named story and a topic's passages. */
  static final int PLACES = 10;

  /** Reciprocal rank fusion: a verse gains 1 / (60 + its place) from each list it is in. */
  private static final double RANK_OFFSET = 60;

  /** A verse that has the words asked for counts this much more than one only close in meaning. */
  private static final double WORDS_WEIGHT = 3;

  private static final String SEARCH = "search";
  private static final String PHRASE = "phrase";
  private static final String TEXT = "text";

  private static final Logger LOG = LoggerFactory.getLogger(SearchService.class);

  /** What a question's searches found: the verses, best first, and those that have its words. */
  private record Ranked(List<Integer> order, Set<Integer> words, Set<Integer> modernWords) {}

  /** A passage shown whole: a story known by name (title) or one chosen for a subject (topic). */
  private record Chosen(Range whole, Range shown, @Nullable String title, @Nullable String topic) {}

  /** Verses next to each other that were found: shown as one place. */
  private static final class Place {
    private int first;
    private int last;
    private final int best;

    Place(final int id) {
      first = id;
      last = id;
      best = id;
    }

    Range range() {
      return new Range(first, last);
    }
  }

  private final QdrantClient qdrant;
  private final Embedder embedder;
  private final Canon canon;
  private final Lists lists;
  private final BibleProperties props;
  private final Recent<Search> recent;

  @Autowired
  public SearchService(
      final QdrantClient qdrant,
      final Embedder embedder,
      final Canon canon,
      final Lists lists,
      final BibleProperties props) {
    this(qdrant, embedder, canon, lists, props, System::currentTimeMillis);
  }

  /** The service with a clock of its own, for tests. */
  SearchService(
      final QdrantClient qdrant,
      final Embedder embedder,
      final Canon canon,
      final Lists lists,
      final BibleProperties props,
      final LongSupplier now) {
    this.qdrant = qdrant;
    this.embedder = embedder;
    this.canon = canon;
    this.lists = lists;
    this.props = props;
    this.recent =
        new Recent<>(props.cacheSize(), Duration.ofMinutes(props.cacheMinutes()).toMillis(), now);
  }

  /**
   * Answers a question: from the recent answers if it was asked a while ago, however it was spaced
   * or capitalised then.
   *
   * @throws IOException if Qdrant can't be reached
   * @throws InterruptedException if interrupted while waiting
   */
  public Search search(final String raw) throws IOException, InterruptedException {
    final String question = raw.trim();
    if (question.isEmpty()) return new Search("empty", false, List.of());
    final String asked = question.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    final Optional<Search> before = recent.get(asked);
    if (before.isPresent()) return before.get();
    final Search found = find(question);
    if (!found.wordsOnly()) recent.put(asked, found);
    return found;
  }

  private Search find(final String question) throws IOException, InterruptedException {
    final Optional<Lookup> lookup = canon.lookup(question);
    if (lookup.isPresent()) return reference(lookup.get());

    final boolean exact =
        question.length() > 2 && question.startsWith("\"") && question.endsWith("\"");
    final String plain = question.replace("\"", "").trim();
    if (Words.of(plain).isEmpty()) return new Search(SEARCH, exact, List.of());

    final Optional<float[]> vector = vector(plain);
    final Ranked ranked =
        vector.isEmpty()
            ? byWords(plain, exact)
            : exact ? exactly(vector.get(), plain) : broadly(vector.get(), plain);

    // A story asked for by name, then the passages chosen for the question's subject; words in
    // quotes ask for neither.
    final List<Chosen> chosen = new ArrayList<>();
    for (final Named named : exact ? List.<Named>of() : lists.namedIn(plain)) {
      chosen.add(
          new Chosen(named.range(), cut(named.range(), props.namedShown()), named.title(), null));
    }
    final int namedCount = chosen.size();
    final Optional<Topic> topic = exact ? Optional.empty() : lists.topicIn(plain);
    for (final Range passage : topic.map(Topic::passages).orElse(List.of())) {
      final boolean fresh = chosen.stream().noneMatch(c -> c.whole().overlaps(passage));
      if (fresh && chosen.size() - namedCount < props.topicPassages()) {
        final String title = topic.orElseThrow().title();
        chosen.add(new Chosen(passage, cut(passage, props.topicShown()), null, title));
      }
    }
    final List<Place> places = places(ranked.order());
    places.removeIf(p -> chosen.stream().anyMatch(c -> c.whole().overlaps(p.range())));

    final Set<Integer> ids = new TreeSet<>();
    chosen.forEach(c -> addAll(ids, c.shown()));
    places.forEach(p -> addAll(ids, context(p)));
    final Map<Integer, Verse> words = qdrant.words(ids);

    final List<Hit> hits = new ArrayList<>();
    chosen.forEach(c -> hits.add(passage(c, words)));
    places.forEach(p -> hits.add(found(p, ranked, words)));
    return new Search(SEARCH, exact, hits, vector.isEmpty());
  }

  /** A question's vector, or none when the embedding service can't give one. */
  private Optional<float[]> vector(final String plain) throws InterruptedException {
    try {
      return Optional.of(embedder.embed(plain));
    } catch (final IOException e) {
      LOG.warn("No vector, searching by words alone: {}", e.toString());
      return Optional.empty();
    }
  }

  /**
   * A question with no vector: the verses with its words as written, then (unless in quotes) those
   * with every word in any order, then the same in today's English; each list in the Bible's order.
   */
  private Ranked byWords(final String plain, final boolean exact)
      throws IOException, InterruptedException {
    final String wanted = exact ? "" : String.join(" ", Words.wanted(plain));
    final List<ObjectNode> searches = new ArrayList<>();
    searches.add(qdrant.havingWords(Wording.KJV, PHRASE, String.join(" ", Words.of(plain)), EACH));
    if (!wanted.isEmpty()) {
      searches.add(qdrant.havingWords(Wording.KJV, TEXT, wanted, EACH));
      searches.add(qdrant.havingWords(Wording.WEB, TEXT, wanted, EACH));
    }
    final List<List<Found>> found = qdrant.run(searches);
    final Set<Integer> words = new LinkedHashSet<>(ids(found.get(0)));
    final Set<Integer> modernWords = new LinkedHashSet<>();
    if (!wanted.isEmpty()) {
      words.addAll(ids(found.get(1)));
      modernWords.addAll(ids(found.get(2)));
      modernWords.removeAll(words);
    }
    final List<Integer> order = new ArrayList<>(words);
    order.addAll(modernWords);
    return new Ranked(order, words, modernWords);
  }

  /** A reference: its verses, with those asked for marked. */
  private Search reference(final Lookup lookup) throws IOException, InterruptedException {
    final Set<Integer> ids = new TreeSet<>();
    addAll(ids, lookup.shown());
    final Map<Integer, Verse> words = qdrant.words(ids);
    final List<Line> lines = new ArrayList<>();
    for (final int id : ids) {
      final Verse v = words.get(id);
      final boolean asked = lookup.asked() != null && lookup.asked().has(id);
      if (v != null) lines.add(new Line(String.valueOf(canon.verse(id)), v.text(), asked, null));
    }
    final String chapter = canon.chapterRef(lookup.shown().first());
    final Hit hit = new Hit(lookup.title(), null, null, chapter, "reference", null, lines);
    return new Search("reference", false, List.of(hit));
  }

  /** Words in quotes: the verses with exactly those words, the closest in meaning first. */
  private Ranked exactly(final float[] vector, final String plain)
      throws IOException, InterruptedException {
    final String phrase = String.join(" ", Words.of(plain));
    final List<Integer> order =
        ids(
            qdrant
                .run(List.of(qdrant.withWords(vector, Wording.KJV, PHRASE, phrase, EACH)))
                .get(0));
    return new Ranked(order, Set.copyOf(order), Set.of());
  }

  /** A question in the asker's words: by words and by meaning, in both wordings, merged. */
  private Ranked broadly(final float[] vector, final String plain)
      throws IOException, InterruptedException {
    final String wanted = String.join(" ", Words.wanted(plain));
    final List<ObjectNode> searches = new ArrayList<>();
    searches.add(qdrant.verses(vector, Wording.KJV, EACH));
    searches.add(qdrant.verses(vector, Wording.WEB, EACH));
    searches.add(qdrant.passages(vector, Wording.KJV, EACH));
    searches.add(qdrant.passages(vector, Wording.WEB, EACH));
    searches.add(
        qdrant.withWords(vector, Wording.KJV, PHRASE, String.join(" ", Words.of(plain)), EACH));
    if (!wanted.isEmpty()) {
      searches.add(qdrant.withWords(vector, Wording.KJV, TEXT, wanted, EACH));
      searches.add(qdrant.withWords(vector, Wording.WEB, TEXT, wanted, EACH));
    }
    final List<List<Found>> found = qdrant.run(searches);

    // The words as written first, then every word in any order; then the same in today's English.
    final Set<Integer> words = new LinkedHashSet<>(ids(found.get(4)));
    final Set<Integer> modernWords = new LinkedHashSet<>();
    if (!wanted.isEmpty()) {
      words.addAll(ids(found.get(5)));
      modernWords.addAll(ids(found.get(6)));
      modernWords.removeAll(words);
    }
    final List<List<Integer>> best = bestVerses(vector, found.get(2), found.get(3));

    final Map<Integer, Double> score = new HashMap<>();
    gain(score, List.copyOf(words), WORDS_WEIGHT);
    gain(score, List.copyOf(modernWords), WORDS_WEIGHT);
    gain(score, ids(found.get(0)), 1);
    gain(score, ids(found.get(1)), 1);
    gain(score, best.get(0), 1);
    gain(score, best.get(1), 1);
    final List<Integer> order =
        score.keySet().stream()
            .sorted(
                Comparator.comparingDouble((Integer id) -> -score.getOrDefault(id, 0.0))
                    .thenComparing(Comparator.naturalOrder()))
            .toList();
    return new Ranked(order, words, modernWords);
  }

  /**
   * Each passage stands for the verse inside it that is closest to the question: one more request
   * ranks the passages' verses, per wording.
   *
   * @return the best verses of the King James passages, then of the modern ones, best passage first
   */
  private List<List<Integer>> bestVerses(
      final float[] vector, final List<Found> kjv, final List<Found> web)
      throws IOException, InterruptedException {
    final List<ObjectNode> searches = new ArrayList<>();
    if (!kjv.isEmpty()) searches.add(qdrant.among(vector, Wording.KJV, inside(kjv)));
    if (!web.isEmpty()) searches.add(qdrant.among(vector, Wording.WEB, inside(web)));
    final List<List<Found>> ranked = searches.isEmpty() ? List.of() : qdrant.run(searches);
    final List<Integer> ofKjv = kjv.isEmpty() ? List.of() : ids(ranked.get(0));
    final List<Integer> ofWeb = web.isEmpty() ? List.of() : ids(ranked.get(ranked.size() - 1));
    return List.of(best(kjv, ofKjv), best(web, ofWeb));
  }

  private static Set<Integer> inside(final List<Found> passages) {
    final Set<Integer> ids = new TreeSet<>();
    passages.forEach(p -> addAll(ids, new Range(p.id(), p.last())));
    return ids;
  }

  /** Per passage, the first of the ranked verses that is inside it; none twice. */
  private static List<Integer> best(final List<Found> passages, final List<Integer> ranked) {
    final Set<Integer> best = new LinkedHashSet<>();
    for (final Found p : passages) {
      ranked.stream().filter(id -> id >= p.id() && id <= p.last()).findFirst().ifPresent(best::add);
    }
    return List.copyOf(best);
  }

  private static void gain(
      final Map<Integer, Double> score, final List<Integer> list, final double weight) {
    for (int place = 0; place < list.size(); place++) {
      score.merge(list.get(place), weight / (RANK_OFFSET + place), Double::sum);
    }
  }

  /** The verses found as places: a verse next to one found earlier joins its place. */
  private List<Place> places(final List<Integer> order) {
    final List<Place> places = new ArrayList<>();
    for (final int id : order) {
      final Optional<Place> next =
          places.stream()
              .filter(p -> canon.sameChapter(p.first, id) && id >= p.first - 1 && id <= p.last + 1)
              .findFirst();
      if (next.isPresent()) {
        next.get().first = Math.min(next.get().first, id);
        next.get().last = Math.max(next.get().last, id);
      } else if (places.size() < PLACES) {
        places.add(new Place(id));
      }
    }
    return places;
  }

  /** A place with the verse before and the verse after it, inside its chapter. */
  private Range context(final Place place) {
    final Range chapter = canon.chapterOf(place.first);
    return new Range(
        Math.max(chapter.first(), place.first - 1), Math.min(chapter.last(), place.last + 1));
  }

  /** What a search found: the verses found marked, each with its wording in today's English. */
  private Hit found(final Place place, final Ranked ranked, final Map<Integer, Verse> words) {
    final List<Line> lines = new ArrayList<>();
    final Range context = context(place);
    for (int id = context.first(); id <= context.last(); id++) {
      final Verse v = words.get(id);
      if (v == null) continue;
      final boolean hit = place.range().has(id);
      final String modern = hit && !v.modern().isEmpty() ? v.modern() : null;
      lines.add(new Line(String.valueOf(canon.verse(id)), v.text(), hit, modern));
    }
    final String how =
        ranked.words().contains(place.best)
            ? "words"
            : ranked.modernWords().contains(place.best) ? "modern" : "meaning";
    return new Hit(
        canon.ref(place.range()), null, null, canon.chapterRef(place.first), how, null, lines);
  }

  /** A whole passage: a story known by name (title) or one of a subject's passages (topic). */
  private Hit passage(final Chosen chosen, final Map<Integer, Verse> words) {
    final Range whole = chosen.whole();
    final Range shown = chosen.shown();
    final List<Line> lines = new ArrayList<>();
    for (int id = shown.first(); id <= shown.last(); id++) {
      final Verse v = words.get(id);
      if (v == null) continue;
      final String number =
          canon.verse(id) == 1 && id > shown.first()
              ? canon.chapter(id) + ":1"
              : String.valueOf(canon.verse(id));
      lines.add(new Line(number, v.text(), false, null));
    }
    final String more =
        shown.last() < whole.last() ? "Goes on to " + canon.ref(whole.last()) + "." : null;
    final String how = chosen.title() == null ? "topic" : "name";
    final String chapter = canon.chapterRef(whole.first());
    return new Hit(canon.ref(whole), chosen.title(), chosen.topic(), chapter, how, more, lines);
  }

  private static Range cut(final Range whole, final int most) {
    return new Range(whole.first(), Math.min(whole.last(), whole.first() + most - 1));
  }

  private static void addAll(final Set<Integer> ids, final Range range) {
    for (int id = range.first(); id <= range.last(); id++) ids.add(id);
  }

  private static List<Integer> ids(final List<Found> found) {
    return found.stream().map(Found::id).toList();
  }
}
