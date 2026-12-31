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

import static net.blantz.bible.Fixtures.CANON;
import static net.blantz.bible.Fixtures.JOHN_3_16;
import static net.blantz.bible.Fixtures.stream;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.blantz.bible.QdrantClient.Found;
import net.blantz.bible.QdrantClient.Verse;
import net.blantz.bible.Views.Hit;
import net.blantz.bible.Views.Line;
import net.blantz.bible.Views.Search;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SearchServiceTest {

  private static final String NAMES =
      "Short Story\tGenesis 1:30-2:2\tshort story\nThe Beginning\tGenesis 1:1-2\tbeginning\n";
  private static final String TOPICS =
      "Light\tlight\tGenesis 1:3-5;Genesis 1:31-2:1;John 3:16;John 3:17\n";

  /**
   * A Qdrant that answers each search from a list by what the search asks for: "kjv/verse",
   * "web/passage", "kjv/phrase:the words", "web/text:the words", "kjv/among:4,5,6,7" (the verses to
   * rank), and with no question to be close to "words/text/phrase:the words",
   * "words/modern/text:the words". Every verse has the words "kjv 7" and "web 7".
   */
  private static final class FakeQdrant extends QdrantClient {
    private final Map<String, List<Found>> answers = new HashMap<>();
    private final List<List<String>> runs = new ArrayList<>();
    private final Set<Integer> missing = new HashSet<>();
    private final Set<Integer> noModern = new HashSet<>();

    FakeQdrant() {
      super(Fixtures.props("http://unused", ""));
    }

    void answer(final String search, final Integer... ids) {
      answers.put(search, List.of(ids).stream().map(id -> new Found(id, id)).toList());
    }

    void passages(final String search, final Found... passages) {
      answers.put(search, List.of(passages));
    }

    private static String key(final ObjectNode search) {
      final String using = search.path("using").asText();
      final JsonNode must = search.path("filter").path("must").path(0);
      final JsonNode match = must.path("match");
      if (!search.has("query")) {
        final String how = match.has("phrase") ? "phrase" : "text";
        return "words/" + must.path("key").asText() + "/" + how + ":" + match.path(how).asText();
      }
      if (must.has("has_id")) {
        final List<String> ids = new ArrayList<>();
        must.path("has_id").forEach(id -> ids.add(id.asText()));
        return using + "/among:" + String.join(",", ids);
      }
      if (match.has("phrase")) return using + "/phrase:" + match.path("phrase").asText();
      if (match.has("text")) return using + "/text:" + match.path("text").asText();
      return using + "/" + match.path("value").asText();
    }

    @Override
    public List<List<Found>> run(final List<ObjectNode> searches) {
      final List<String> keys = searches.stream().map(FakeQdrant::key).toList();
      runs.add(keys);
      return keys.stream().map(k -> answers.getOrDefault(k, List.of())).toList();
    }

    @Override
    public Map<Integer, Verse> words(final Collection<Integer> ids) {
      final Map<Integer, Verse> words = new HashMap<>();
      for (final int id : ids) {
        if (!missing.contains(id)) {
          words.put(id, new Verse("kjv " + id, noModern.contains(id) ? "" : "web " + id));
        }
      }
      return words;
    }
  }

  private final FakeQdrant qdrant = new FakeQdrant();
  private final Embedder embedder = mock(Embedder.class);
  private final long[] clock = {1_000};
  private SearchService search;

  @BeforeEach
  void setUp() throws Exception {
    when(embedder.embed(anyString())).thenReturn(new float[] {1f});
    search =
        new SearchService(
            qdrant,
            embedder,
            CANON,
            new Lists(CANON, stream(NAMES), stream(TOPICS)),
            Fixtures.props("http://unused", ""),
            () -> clock[0]);
  }

  private static List<Tuple> places(final Search found) {
    return found.hits().stream().map(h -> Tuple.tuple(h.ref(), h.how())).toList();
  }

  private static List<String> numbers(final Hit hit) {
    return hit.verses().stream().map(Line::n).toList();
  }

  @Test
  void anEmptyQuestionFindsNothingAndAsksNothing() throws Exception {
    assertThat(search.search("  ")).isEqualTo(new Search("empty", false, List.of()));
    assertThat(search.search("?!")).isEqualTo(new Search("search", false, List.of()));
    assertThat(search.search("\"\"")).isEqualTo(new Search("search", false, List.of()));
    assertThat(search.search("\"?\"")).isEqualTo(new Search("search", true, List.of()));
    assertThat(search.search("?!\"")).isEqualTo(new Search("search", false, List.of()));
    assertThat(search.search("\"?!")).isEqualTo(new Search("search", false, List.of()));
    verifyNoInteractions(embedder);
    assertThat(qdrant.runs).isEmpty();
  }

  @Test
  void aReferenceIsLookedUpWithTheVersesAskedForMarked() throws Exception {
    qdrant.missing.add(JOHN_3_16 - 2);

    final Search found = search.search("John 3:16");

    assertThat(found.kind()).isEqualTo("reference");
    assertThat(found.hits())
        .containsExactly(
            new Hit(
                "John 3:16",
                null,
                null,
                "John 3",
                "reference",
                null,
                List.of(
                    new Line("15", "kjv 26135", false, null),
                    new Line("16", "kjv 26136", true, null),
                    new Line("17", "kjv 26137", false, null),
                    new Line("18", "kjv 26138", false, null))));
    verifyNoInteractions(embedder);
  }

  @Test
  void aChapterIsShownWholeWithNothingMarked() throws Exception {
    final Hit chapter = search.search("gen 2").hits().get(0);

    assertThat(chapter.ref()).isEqualTo("Genesis 2");
    assertThat(chapter.chapter()).isEqualTo("Genesis 2");
    assertThat(chapter.verses()).hasSize(25).noneMatch(Line::hit);
  }

  @Test
  void wordsInQuotesFindOnlyVersesWithExactlyThoseWords() throws Exception {
    qdrant.answer("kjv/phrase:short story light", 100, 101);

    final Search found = search.search("\"Short story, light\"");

    assertThat(found.exact()).isTrue();
    assertThat(qdrant.runs).containsExactly(List.of("kjv/phrase:short story light"));
    verify(embedder).embed("Short story, light");
    assertThat(found.hits())
        .containsExactly(
            new Hit(
                "Genesis 4:21-22",
                null,
                null,
                "Genesis 4",
                "words",
                null,
                List.of(
                    new Line("20", "kjv 99", false, null),
                    new Line("21", "kjv 100", true, "web 100"),
                    new Line("22", "kjv 101", true, "web 101"),
                    new Line("23", "kjv 102", false, null))));
  }

  @Test
  void aQuestionIsSearchedByWordsAndMeaningInBothWordingsAndTheListsAreMerged() throws Exception {
    qdrant.answer("kjv/verse", 100, 200);
    qdrant.answer("web/verse", 200, 300);
    qdrant.passages("kjv/passage", new Found(400, 403));
    qdrant.passages("web/passage", new Found(500, 503));
    qdrant.answer("kjv/among:400,401,402,403", 402, 400);
    qdrant.answer("web/among:500,501,502,503", 501);
    qdrant.answer("kjv/phrase:love thy neighbour", 600);
    qdrant.answer("kjv/text:love thy neighbour", 600, 100);
    qdrant.answer("web/text:love thy neighbour", 100, 700);

    final Search found = search.search("\"Love thy neighbour");

    assertThat(found.exact()).isFalse();
    assertThat(qdrant.runs)
        .containsExactly(
            List.of(
                "kjv/verse",
                "web/verse",
                "kjv/passage",
                "web/passage",
                "kjv/phrase:love thy neighbour",
                "kjv/text:love thy neighbour",
                "web/text:love thy neighbour"),
            List.of("kjv/among:400,401,402,403", "web/among:500,501,502,503"));
    // 100 has the words and is close in meaning; 600 and 700 have the words (700 in today's
    // English); 200 is close in both wordings; 402 and 501 are their passages' best verses.
    assertThat(found.hits())
        .extracting(Hit::ref, Hit::how)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(CANON.ref(100), "words"),
            org.assertj.core.groups.Tuple.tuple(CANON.ref(600), "words"),
            org.assertj.core.groups.Tuple.tuple(CANON.ref(700), "modern"),
            org.assertj.core.groups.Tuple.tuple(CANON.ref(200), "meaning"),
            org.assertj.core.groups.Tuple.tuple(CANON.ref(402), "meaning"),
            org.assertj.core.groups.Tuple.tuple(CANON.ref(501), "meaning"),
            org.assertj.core.groups.Tuple.tuple(CANON.ref(300), "meaning"));
  }

  @Test
  void versesNextToEachOtherAreOnePlaceInsideTheirChapter() throws Exception {
    qdrant.answer("kjv/verse", 100, 101, 99, 103, 96, 30, 31);
    qdrant.passages("kjv/passage", new Found(400, 403));
    qdrant.noModern.add(100);
    qdrant.missing.add(98);

    final List<Hit> hits = search.search("peace").hits();

    assertThat(qdrant.runs.get(1)).containsExactly("kjv/among:400,401,402,403");
    assertThat(hits)
        .extracting(Hit::ref)
        .containsExactly(
            "Genesis 4:20-22", "Genesis 4:24", "Genesis 4:17", "Genesis 1:31", "Genesis 2:1");
    assertThat(hits.get(0).verses())
        .containsExactly(
            new Line("20", "kjv 99", true, "web 99"),
            new Line("21", "kjv 100", true, null),
            new Line("22", "kjv 101", true, "web 101"),
            new Line("23", "kjv 102", false, null));
    assertThat(numbers(hits.get(1))).containsExactly("23", "24", "25");
    assertThat(numbers(hits.get(2))).containsExactly("16", "17", "18");
    assertThat(numbers(hits.get(3))).containsExactly("30", "31");
    assertThat(numbers(hits.get(4))).containsExactly("1", "2");
  }

  @Test
  void eachPassageStandsForTheVerseInsideItThatIsClosest() throws Exception {
    qdrant.passages("kjv/passage", new Found(400, 403), new Found(410, 413), new Found(420, 423));
    // Ranked over all three passages' verses: each passage takes the first that is its own.
    qdrant.answer(
        "kjv/among:400,401,402,403,410,411,412,413,420,421,422,423", 412, 403, 420, 400, 421);

    final List<Hit> hits = search.search("peace").hits();

    assertThat(hits)
        .extracting(Hit::ref)
        .containsExactly(CANON.ref(403), CANON.ref(412), CANON.ref(420));
  }

  @Test
  void showsTenPlacesAtMost() throws Exception {
    qdrant.answer(
        "kjv/verse", 1000, 1100, 1200, 1300, 1400, 1500, 1600, 1700, 1800, 1900, 2000, 2100, 1001);
    qdrant.passages("web/passage", new Found(5000, 5003));
    qdrant.answer("web/among:5000,5001,5002,5003", 5002);

    final List<Hit> hits = search.search("peace").hits();

    assertThat(qdrant.runs.get(1)).containsExactly("web/among:5000,5001,5002,5003");
    assertThat(hits).hasSize(SearchService.PLACES);
    assertThat(hits.get(0).ref()).isEqualTo("Genesis 34:20-21");
    assertThat(hits.get(1).ref()).isEqualTo(CANON.ref(5002));
    assertThat(hits.get(9).ref()).isEqualTo(CANON.ref(1800));
  }

  @Test
  void aQuestionOfLittleWordsIsSearchedByMeaningAndAsAPhrase() throws Exception {
    assertThat(search.search("what is the").hits()).isEmpty();

    assertThat(qdrant.runs)
        .containsExactly(
            List.of(
                "kjv/verse", "web/verse", "kjv/passage", "web/passage", "kjv/phrase:what is the"));
  }

  @Test
  void aStoryAskedForByNameAndATopicsPassagesComeFirst() throws Exception {
    // 30 is inside the story, 26136 and 3 inside the topic's passages: not shown twice.
    qdrant.answer("kjv/verse", 30, JOHN_3_16, 5000, 3);

    final List<Hit> hits = search.search("a short story about light").hits();

    assertThat(hits).hasSize(4);
    assertThat(hits.get(0))
        .isEqualTo(
            new Hit(
                "Genesis 1:30-2:2",
                "Short Story",
                null,
                "Genesis 1",
                "name",
                "Goes on to Genesis 2:2.",
                List.of(
                    new Line("30", "kjv 29", false, null),
                    new Line("31", "kjv 30", false, null),
                    new Line("2:1", "kjv 31", false, null))));
    // "Genesis 1:31-2:1" is part of the story already, and two passages are the most.
    assertThat(hits.get(1))
        .isEqualTo(
            new Hit(
                "Genesis 1:3-5",
                null,
                "Light",
                "Genesis 1",
                "topic",
                "Goes on to Genesis 1:5.",
                List.of(new Line("3", "kjv 2", false, null), new Line("4", "kjv 3", false, null))));
    assertThat(hits.get(2))
        .isEqualTo(
            new Hit(
                "John 3:16",
                null,
                "Light",
                "John 3",
                "topic",
                null,
                List.of(new Line("16", "kjv 26136", false, null))));
    assertThat(hits.get(3).ref()).isEqualTo(CANON.ref(5000));
    assertThat(hits.get(3).how()).isEqualTo("meaning");
  }

  @Test
  void aPassageFromAChaptersStartIsNumberedPlainlyAndAMissingVerseIsLeftOut() throws Exception {
    qdrant.missing.add(30);

    final List<Hit> hits = search.search("the short story of the beginning").hits();

    assertThat(hits).extracting(Hit::title).containsExactly("Short Story", "The Beginning");
    assertThat(numbers(hits.get(0))).containsExactly("30", "2:1");
    assertThat(numbers(hits.get(1))).containsExactly("1", "2");
    assertThat(hits.get(1).more()).isNull();
  }

  @Test
  void aQuestionAskedAgainIsAnsweredFromTheLastAnswerHoweverItIsSpacedOrCapitalised()
      throws Exception {
    qdrant.answer("kjv/verse", 100);

    final Search first = search.search("Be not  afraid");
    qdrant.answer("kjv/verse", 200);

    assertThat(search.search(" be NOT\tafraid ")).isSameAs(first);
    assertThat(search.search("John 3:16")).isSameAs(search.search("john 3:16"));
    verify(embedder, times(1)).embed(anyString());
    assertThat(qdrant.runs).hasSize(1);
  }

  @Test
  void anAnswerIsKeptOnlySoLongAndOnlySoManyAreKept() throws Exception {
    qdrant.answer("kjv/verse", 100);
    final Search first = search.search("peace");
    clock[0] += 10 * 60_000 - 1;
    assertThat(search.search("peace")).isSameAs(first);

    // Ten minutes after it was first had it is worked out again.
    clock[0] += 1;
    final Search second = search.search("peace");
    assertThat(second).isEqualTo(first).isNotSameAs(first);

    // Three are kept: a fourth question puts out the one unasked for longest.
    search.search("joy");
    search.search("hope");
    assertThat(search.search("peace")).isSameAs(second);
    search.search("faith");
    assertThat(search.search("peace")).isSameAs(second);
    final int runs = qdrant.runs.size();
    search.search("joy");
    assertThat(qdrant.runs).hasSize(runs + 1);
  }

  @Test
  void withoutTheEmbedderAQuestionIsSearchedByItsWordsAloneAndTheAnswerIsNotKept()
      throws Exception {
    when(embedder.embed(anyString())).thenThrow(new IOException("Embedding error: HTTP 503"));
    qdrant.answer("words/text/phrase:a short story about light", 700);
    qdrant.answer("words/text/text:short story light", 700, 600, 5000);
    qdrant.answer("words/modern/text:short story light", 600, 800);

    final Search found = search.search("a short story about light");

    assertThat(found.wordsOnly()).isTrue();
    assertThat(found.exact()).isFalse();
    assertThat(qdrant.runs)
        .containsExactly(
            List.of(
                "words/text/phrase:a short story about light",
                "words/text/text:short story light",
                "words/modern/text:short story light"));
    // The story known by name and the topic's passages still come first; then the words as
    // written, every word in any order, and the same in today's English.
    assertThat(places(found))
        .containsExactly(
            Tuple.tuple("Genesis 1:30-2:2", "name"),
            Tuple.tuple("Genesis 1:3-5", "topic"),
            Tuple.tuple("John 3:16", "topic"),
            Tuple.tuple(CANON.ref(700), "words"),
            Tuple.tuple(CANON.ref(600), "words"),
            Tuple.tuple(CANON.ref(5000), "words"),
            Tuple.tuple(CANON.ref(800), "modern"));

    // Asked again it is searched again, so the whole answer is had once the embedder is back.
    search.search("a short story about light");
    assertThat(qdrant.runs).hasSize(2);
    verify(embedder, times(2)).embed("a short story about light");
  }

  @Test
  void withoutTheEmbedderWordsInQuotesAndLittleWordsAreSearchedAsAPhraseOnly() throws Exception {
    when(embedder.embed(anyString())).thenThrow(new IOException("timed out"));
    qdrant.answer("words/text/phrase:short story light", 100, 101);
    qdrant.answer("words/text/text:short story light", 900);

    final Search quoted = search.search("\"Short story, light\"");
    final Search little = search.search("what is the");

    assertThat(quoted.exact()).isTrue();
    assertThat(quoted.wordsOnly()).isTrue();
    assertThat(places(quoted)).containsExactly(Tuple.tuple("Genesis 4:21-22", "words"));
    assertThat(little).isEqualTo(new Search("search", false, List.of(), true));
    assertThat(qdrant.runs)
        .containsExactly(
            List.of("words/text/phrase:short story light"),
            List.of("words/text/phrase:what is the"));
  }

  @Test
  void aWholeAnswerIsNotSearchedByWordsAlone() throws Exception {
    assertThat(search.search("peace").wordsOnly()).isFalse();
    assertThat(search.search("John 3:16").wordsOnly()).isFalse();
  }
}
