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
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.UncheckedIOException;
import net.blantz.bible.Canon.Lookup;
import net.blantz.bible.Canon.Range;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class CanonTest {

  private static final int LAST = 31_101;

  @Test
  void numbersEveryVerseInBibleOrder() {
    assertThat(CANON.size()).isEqualTo(31_102);
    assertThat(CANON.ref(0)).isEqualTo("Genesis 1:1");
    assertThat(CANON.ref(30)).isEqualTo("Genesis 1:31");
    assertThat(CANON.ref(31)).isEqualTo("Genesis 2:1");
    assertThat(CANON.ref(JOHN_3_16)).isEqualTo("John 3:16");
    assertThat(CANON.ref(LAST)).isEqualTo("Revelation 22:21");
    assertThat(CANON.chapterRef(JOHN_3_16)).isEqualTo("John 3");
    assertThat(CANON.chapter(JOHN_3_16)).isEqualTo(3);
    assertThat(CANON.verse(JOHN_3_16)).isEqualTo(16);
    assertThat(CANON.chapterOf(JOHN_3_16)).isEqualTo(new Range(JOHN_3_16 - 15, JOHN_3_16 + 20));
    assertThat(CANON.chapterOf(31)).isEqualTo(new Range(31, 55));
  }

  @Test
  void knowsWhichVersesShareAChapter() {
    assertThat(CANON.sameChapter(0, 30)).isTrue();
    assertThat(CANON.sameChapter(30, 31)).isFalse();
    assertThat(CANON.sameChapter(31, 30)).isFalse();
    assertThat(CANON.sameChapter(JOHN_3_16, JOHN_3_16)).isTrue();
  }

  @Test
  void aRangeKnowsWhatIsInItAndWhatItOverlaps() {
    final Range range = new Range(10, 20);
    assertThat(range.has(10)).isTrue();
    assertThat(range.has(20)).isTrue();
    assertThat(range.has(9)).isFalse();
    assertThat(range.has(21)).isFalse();
    assertThat(range.overlaps(new Range(20, 30))).isTrue();
    assertThat(range.overlaps(new Range(0, 10))).isTrue();
    assertThat(range.overlaps(new Range(21, 30))).isFalse();
    assertThat(range.overlaps(new Range(0, 9))).isFalse();
  }

  @Test
  void namesARangeTheShortestWay() {
    assertThat(CANON.ref(new Range(JOHN_3_16, JOHN_3_16))).isEqualTo("John 3:16");
    assertThat(CANON.ref(new Range(JOHN_3_16, JOHN_3_16 + 2))).isEqualTo("John 3:16-18");
    assertThat(CANON.ref(new Range(31, 55))).isEqualTo("Genesis 2");
    assertThat(CANON.ref(new Range(29, 32))).isEqualTo("Genesis 1:30-2:2");
  }

  @Test
  void readsItsNumberingFromTheFileItIsGiven() {
    // Genesis 1 with 3 verses, Genesis 2 with 2, Exodus 1 with 4.
    final Canon small = new Canon(Fixtures.stream("0\t1\t3\t0\n0\t2\t2\t3\n1\t1\t4\t5\n"));

    assertThat(small.size()).isEqualTo(9);
    assertThat(small.ref(2)).isEqualTo("Genesis 1:3");
    assertThat(small.ref(4)).isEqualTo("Genesis 2:2");
    assertThat(small.ref(8)).isEqualTo("Exodus 1:4");
    assertThat(small.chapterOf(4)).isEqualTo(new Range(3, 4));
    assertThat(small.lookup("exodus 1:2").map(Lookup::asked)).contains(new Range(6, 6));
    assertThat(small.lookup("exodus 2")).isEmpty();
    assertThat(new Canon().size()).isEqualTo(31_102);
  }

  @Test
  void aVerseIsShownWithTwoEitherSide() {
    final Lookup lookup = CANON.lookup(" John 3:16 ").orElseThrow();
    assertThat(lookup.title()).isEqualTo("John 3:16");
    assertThat(lookup.asked()).isEqualTo(new Range(JOHN_3_16, JOHN_3_16));
    assertThat(lookup.shown()).isEqualTo(new Range(JOHN_3_16 - 2, JOHN_3_16 + 2));
  }

  @Test
  void aChapterIsShownWholeAndVersesNeverPastItsEnds() {
    final Lookup chapter = CANON.lookup("gen 2").orElseThrow();
    assertThat(chapter.title()).isEqualTo("Genesis 2");
    assertThat(chapter.asked()).isNull();
    assertThat(chapter.shown()).isEqualTo(new Range(31, 55));

    final Lookup start = CANON.lookup("Genesis 2:1-2").orElseThrow();
    assertThat(start.shown()).isEqualTo(new Range(31, 34));
    final Lookup end = CANON.lookup("rev. 22:20-99").orElseThrow();
    assertThat(end.title()).isEqualTo("Revelation 22:20-21");
    assertThat(end.shown()).isEqualTo(new Range(LAST - 3, LAST));
  }

  @ParameterizedTest
  @CsvSource({
    "Genesis 1, Genesis 1",
    "gen 1:1, Genesis 1:1",
    "job 1:21, Job 1:21",
    "isa 40:31, Isaiah 40:31",
    "ps 23, Psalm 23",
    "Psalm 23:1, Psalm 23:1",
    "psalms 119:105, Psalm 119:105",
    "1 cor 13:4-7, 1 Corinthians 13:4-7",
    "1cor 13.4, 1 Corinthians 13:4",
    "ii kings 4, 2 Kings 4",
    "second kings 4, 2 Kings 4",
    "i john 4:8, 1 John 4:8",
    "first john 4:8, 1 John 4:8",
    "iii john 1, 3 John 1",
    "third john 1:2, 3 John 1:2",
    "isaiah 40:31, Isaiah 40:31",
    "matt 5, Matthew 5",
    "jn 3:16–17, John 3:16-17",
    "phil 4:13, Philippians 4:13",
    "jud 1, Jude 1",
    "judges 1, Judges 1",
    "song 2, Song of Solomon 2",
    "REVELATIONS 1:8, Revelation 1:8",
  })
  void readsAReferenceHoweverItIsWritten(final String asked, final String title) {
    assertThat(CANON.lookup(asked)).map(Lookup::title).contains(title);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "love thy neighbour",
        "john",
        "john 99",
        "john 3:0",
        "john 3:99",
        "john 3:17-16",
        "ge 1",
        "xyz 3",
        "the 10 commandments",
        "",
      })
  void whatIsNotAReferenceIsNone(final String asked) {
    assertThat(CANON.lookup(asked)).isEmpty();
  }

  @Test
  void placesThePassagesOfTheLists() {
    assertThat(CANON.range("Genesis 2")).contains(new Range(31, 55));
    assertThat(CANON.range("John 3:16")).contains(new Range(JOHN_3_16, JOHN_3_16));
    assertThat(CANON.range(" John 3:16-18 ")).contains(new Range(JOHN_3_16, JOHN_3_16 + 2));
    assertThat(CANON.range("Genesis 1:30-2:2")).contains(new Range(29, 32));
    assertThat(CANON.range("1 John 4:8").map(CANON::ref)).contains("1 John 4:8");
    assertThat(CANON.range("Psalm 23").map(CANON::ref)).contains("Psalm 23");
    // To the very ends of chapters, and from the Bible's first chapter.
    assertThat(CANON.range("Genesis 1")).contains(new Range(0, 30));
    assertThat(CANON.range("Genesis 1:1-2")).contains(new Range(0, 1));
    assertThat(CANON.range("Genesis 1:31")).contains(new Range(30, 30));
    assertThat(CANON.range("Genesis 1:30-31")).contains(new Range(29, 30));
    assertThat(CANON.range("Genesis 1:31-2:25")).contains(new Range(30, 55));
    // An end verse of 1 is the first verse of its chapter, not nothing.
    assertThat(CANON.range("Genesis 1:30-2:1")).contains(new Range(29, 31));
    assertThat(CANON.range("Genesis 1:1-1")).contains(new Range(0, 0));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Nowhere 1",
        "Luke 99",
        "Luke 15:0",
        "Luke 15:99",
        "Luke 15:11-0",
        "Luke 15:11-99",
        "Luke 15:11-99:2",
        "Luke 15:0-5",
        "Luke 15:40-17:5",
        "Luke 15:11-16:0",
        "Luke 15:11-16:99",
        "Luke 15:20-10",
        "Luke",
        "",
      })
  void aPassageThatPointsNowhereIsNone(final String passage) {
    assertThat(CANON.range(passage)).isEmpty();
  }

  @Test
  void aBookIsFoundByNameAbbreviationOrFirstLetters() {
    assertThat(Canon.bookIndex("genesis")).isZero();
    assertThat(Canon.bookIndex("gen")).isZero();
    assertThat(Canon.bookIndex("ps")).isEqualTo(18);
    assertThat(Canon.bookIndex("1john")).isEqualTo(61);
    assertThat(Canon.bookIndex("john")).isEqualTo(42);
    assertThat(Canon.bookIndex("jude")).isEqualTo(64);
    assertThat(Canon.bookIndex("job")).isEqualTo(17);
    assertThat(Canon.bookIndex("phil")).isEqualTo(49);
    assertThat(Canon.bookIndex("ge")).isEqualTo(-1);
    assertThat(Canon.bookIndex("nowhere")).isEqualTo(-1);
  }

  @Test
  void aNumberingThatCannotBeReadStopsTheApp() {
    assertThatThrownBy(() -> new Canon(Fixtures.broken())).isInstanceOf(UncheckedIOException.class);
  }
}
