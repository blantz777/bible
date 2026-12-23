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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The Bible's numbering: which verse has which id in the collection (0 is Genesis 1:1, counting on
 * in Bible order), and what a reference such as "1 Cor 13:4-7" points at. It knows no verse's
 * words: those are in Qdrant. Read from {@code bible/chapters.tsv}, which load/load_bible.py
 * writes.
 */
@Component
public class Canon {

  static final List<String> BOOKS =
      List.of(
          "Genesis",
          "Exodus",
          "Leviticus",
          "Numbers",
          "Deuteronomy",
          "Joshua",
          "Judges",
          "Ruth",
          "1 Samuel",
          "2 Samuel",
          "1 Kings",
          "2 Kings",
          "1 Chronicles",
          "2 Chronicles",
          "Ezra",
          "Nehemiah",
          "Esther",
          "Job",
          "Psalms",
          "Proverbs",
          "Ecclesiastes",
          "Song of Solomon",
          "Isaiah",
          "Jeremiah",
          "Lamentations",
          "Ezekiel",
          "Daniel",
          "Hosea",
          "Joel",
          "Amos",
          "Obadiah",
          "Jonah",
          "Micah",
          "Nahum",
          "Habakkuk",
          "Zephaniah",
          "Haggai",
          "Zechariah",
          "Malachi",
          "Matthew",
          "Mark",
          "Luke",
          "John",
          "Acts",
          "Romans",
          "1 Corinthians",
          "2 Corinthians",
          "Galatians",
          "Ephesians",
          "Philippians",
          "Colossians",
          "1 Thessalonians",
          "2 Thessalonians",
          "1 Timothy",
          "2 Timothy",
          "Titus",
          "Philemon",
          "Hebrews",
          "James",
          "1 Peter",
          "2 Peter",
          "1 John",
          "2 John",
          "3 John",
          "Jude",
          "Revelation");

  private static final int PSALMS = 18;

  private static final Map<String, String> ALIASES =
      Map.ofEntries(
          Map.entry("psalm", "Psalms"),
          Map.entry("ps", "Psalms"),
          Map.entry("psa", "Psalms"),
          Map.entry("pr", "Proverbs"),
          Map.entry("prov", "Proverbs"),
          Map.entry("song", "Song of Solomon"),
          Map.entry("songofsongs", "Song of Solomon"),
          Map.entry("canticles", "Song of Solomon"),
          Map.entry("mt", "Matthew"),
          Map.entry("mk", "Mark"),
          Map.entry("lk", "Luke"),
          Map.entry("jn", "John"),
          Map.entry("1jn", "1 John"),
          Map.entry("2jn", "2 John"),
          Map.entry("3jn", "3 John"),
          Map.entry("jas", "James"),
          Map.entry("revelations", "Revelation"),
          Map.entry("rev", "Revelation"),
          Map.entry("phil", "Philippians"),
          Map.entry("jud", "Jude"));

  /**
   * A book, a chapter, and perhaps a verse or verses: "ii kings 4", "John 3:16", "1 cor 13:4-7".
   */
  private static final Pattern ASKED =
      Pattern.compile(
          "^((?:[1-3]|i{1,3}|first|second|third)?\\s*[a-z][a-z .]*?)\\s*(\\d+)"
              + "(?:\\s*[:.]\\s*(\\d+)(?:\\s*[-–]\\s*(\\d+))?)?$");

  /** A passage in the lists: "Psalm 23", "Matthew 7:12", "Luke 15:11-32", "Matthew 5:1-7:29". */
  private static final Pattern LISTED =
      Pattern.compile("^(.+?) (\\d+)(?::(\\d+))?(?:-(?:(\\d+):)?(\\d+))?$");

  private final int[] book;
  private final int[] chapter;
  private final int[] count;
  private final int[] first;

  /** The numbering in the app's own resources. */
  public Canon() {
    this(Canon.class.getResourceAsStream("/bible/chapters.tsv"));
  }

  Canon(final InputStream chapters) {
    final List<int[]> rows = new ArrayList<>();
    try (BufferedReader in =
        new BufferedReader(new InputStreamReader(chapters, StandardCharsets.UTF_8))) {
      for (String line = in.readLine(); line != null; line = in.readLine()) {
        rows.add(Arrays.stream(line.split("\t")).mapToInt(Integer::parseInt).toArray());
      }
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
    book = rows.stream().mapToInt(r -> r[0]).toArray();
    chapter = rows.stream().mapToInt(r -> r[1]).toArray();
    count = rows.stream().mapToInt(r -> r[2]).toArray();
    first = rows.stream().mapToInt(r -> r[3]).toArray();
  }

  /**
   * Verses first..last by their ids, all the Bible's or part of it.
   *
   * @param first the first verse
   * @param last the last verse
   */
  public record Range(int first, int last) {

    boolean has(final int id) {
      return id >= first && id <= last;
    }

    boolean overlaps(final Range other) {
      return first <= other.last && last >= other.first;
    }
  }

  /**
   * What a typed reference points at.
   *
   * @param title how to name it: "Psalm 23", "John 3:16", "1 Corinthians 13:4-7"
   * @param shown the verses to show: the chapter, or the verses asked for with two either side
   * @param asked the verses asked for, or null when a whole chapter was
   */
  public record Lookup(String title, Range shown, @Nullable Range asked) {}

  /** How many verses there are. */
  public int size() {
    return first[first.length - 1] + count[count.length - 1];
  }

  /** The chapter a verse is in, as the verses of that chapter. */
  public Range chapterOf(final int id) {
    final int c = row(id);
    return new Range(first[c], first[c] + count[c] - 1);
  }

  /** Whether two verses are in the same chapter. */
  public boolean sameChapter(final int a, final int b) {
    return row(a) == row(b);
  }

  /** The verse's number in its chapter. */
  public int verse(final int id) {
    return id - first[row(id)] + 1;
  }

  /** The chapter's number in its book. */
  public int chapter(final int id) {
    return chapter[row(id)];
  }

  /** "John 3:16"; a psalm is "Psalm 23:1". */
  public String ref(final int id) {
    return chapterRef(id) + ":" + verse(id);
  }

  /** "John 3"; a psalm is "Psalm 23". */
  public String chapterRef(final int id) {
    final int c = row(id);
    return (book[c] == PSALMS ? "Psalm" : BOOKS.get(book[c])) + " " + chapter[c];
  }

  /** "John 3:16", "John 3:16-18", "Matthew 5:1-7:29", or "Psalm 23" for exactly one chapter. */
  public String ref(final Range range) {
    if (range.first() == range.last()) return ref(range.first());
    if (range.equals(chapterOf(range.first()))) return chapterRef(range.first());
    final String end =
        sameChapter(range.first(), range.last())
            ? String.valueOf(verse(range.last()))
            : chapter(range.last()) + ":" + verse(range.last());
    return ref(range.first()) + "-" + end;
  }

  /** What a question that is a reference asks for; empty when it is not one, or points nowhere. */
  public Optional<Lookup> lookup(final String question) {
    final Matcher m = ASKED.matcher(question.toLowerCase(Locale.ROOT).trim());
    if (!m.matches()) return Optional.empty();
    final String name = m.group(1).replace(".", "").replace(" ", "");
    // "isaiah" is a book as it stands; "ijohn" and "firstjohn" are one once numbered.
    final int bookNo = Math.max(bookIndex(name), bookIndex(numbered(name)));
    final int c = row(bookNo, Integer.parseInt(m.group(2)));
    if (c < 0) return Optional.empty();
    final Range whole = new Range(first[c], first[c] + count[c] - 1);
    if (m.group(3) == null) return Optional.of(new Lookup(ref(whole), whole, null));
    final int from = Integer.parseInt(m.group(3));
    final int to = Math.min(m.group(4) == null ? from : Integer.parseInt(m.group(4)), count[c]);
    if (from < 1 || from > to) return Optional.empty();
    final Range asked = new Range(first[c] + from - 1, first[c] + to - 1);
    final Range shown =
        new Range(
            Math.max(whole.first(), asked.first() - 2), Math.min(whole.last(), asked.last() + 2));
    return Optional.of(new Lookup(ref(asked), shown, asked));
  }

  /** The verses a passage in the lists names; empty when it points nowhere. */
  public Optional<Range> range(final String passage) {
    final Matcher m = LISTED.matcher(passage.trim());
    if (!m.matches()) return Optional.empty();
    final int b = bookIndex(m.group(1).toLowerCase(Locale.ROOT).replace(" ", ""));
    final int c1 = row(b, Integer.parseInt(m.group(2)));
    if (c1 < 0) return Optional.empty();
    if (m.group(3) == null) return Optional.of(new Range(first[c1], first[c1] + count[c1] - 1));
    final int v1 = Integer.parseInt(m.group(3));
    final int c2 = m.group(4) == null ? c1 : row(b, Integer.parseInt(m.group(4)));
    final int v2 = m.group(5) == null ? v1 : Integer.parseInt(m.group(5));
    if (c2 < 0 || v1 < 1 || v1 > count[c1] || v2 < 1 || v2 > count[c2]) return Optional.empty();
    final Range range = new Range(first[c1] + v1 - 1, first[c2] + v2 - 1);
    return range.first() <= range.last() ? Optional.of(range) : Optional.empty();
  }

  /**
   * A book by an abbreviation, or by its name without spaces or the first letters of it (three or
   * more: no book's whole name begins an earlier book's); -1 for none.
   */
  static int bookIndex(final String name) {
    final String alias = ALIASES.get(name);
    if (alias != null) return BOOKS.indexOf(alias);
    for (int i = 0; i < BOOKS.size() && name.length() >= 3; i++) {
      if (compact(i).startsWith(name)) return i;
    }
    return -1;
  }

  /** "iikings" and "secondkings" as "2kings": a book's number as a digit. */
  private static String numbered(final String name) {
    return name.replaceFirst("^(iii|third)", "3")
        .replaceFirst("^(ii|second)", "2")
        .replaceFirst("^(i|first)", "1");
  }

  private static String compact(final int bookNo) {
    return BOOKS.get(bookNo).toLowerCase(Locale.ROOT).replace(" ", "");
  }

  /** The row of a book's chapter, or -1 when the book has no such chapter. */
  private int row(final int bookNo, final int chapterNo) {
    for (int c = 0; c < book.length; c++) {
      if (book[c] == bookNo && chapter[c] == chapterNo) return c;
    }
    return -1;
  }

  /** The row of the chapter a verse is in. */
  private int row(final int id) {
    final int at = Arrays.binarySearch(first, id);
    return at >= 0 ? at : -at - 2;
  }
}
