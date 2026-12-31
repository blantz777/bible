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

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** What the page is sent. */
// Only a home for the records below: nothing to instantiate, and no static methods to give it.
@SuppressWarnings("PMD.MissingStaticMethodInNonInstantiatableClass")
final class Views {

  private Views() {}

  /**
   * One verse as shown.
   *
   * @param n its number; a chapter's first verse inside a longer passage is "7:1"
   * @param text the King James wording
   * @param hit whether this is the verse found (the others are its context)
   * @param modern the World English Bible's wording, for a verse found by a search
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  record Line(String n, String text, boolean hit, @Nullable String modern) {}

  /**
   * One result: a place in the Bible.
   *
   * @param ref where, "Luke 15:11-32"
   * @param title the name a story is known by, when that is how it was found
   * @param topic the subject it was chosen for, when that is how it was found
   * @param chapter its chapter, "Luke 15", for reading on
   * @param how "reference", "name", "topic", "words", "modern" or "meaning"
   * @param more "Goes on to …" when the passage is longer than what is shown
   * @param verses the verses shown
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  record Hit(
      String ref,
      @Nullable String title,
      @Nullable String topic,
      String chapter,
      String how,
      @Nullable String more,
      List<Line> verses) {}

  /**
   * A search's answer.
   *
   * @param kind "empty", "reference" or "search"
   * @param exact whether the question was in quotes
   * @param hits the results, best first
   * @param wordsOnly whether the question was searched by its words alone, because its meaning
   *     could not be had (the embedding service was down)
   */
  record Search(String kind, boolean exact, List<Hit> hits, boolean wordsOnly) {

    /** An answer from a whole search. */
    Search(final String kind, final boolean exact, final List<Hit> hits) {
      this(kind, exact, hits, false);
    }
  }

  /**
   * A day's verse.
   *
   * @param date the day, 2026-12-14
   * @param id the verse's number in the collection
   * @param ref "Psalm 147:4"
   * @param chapter "Psalm 147"
   * @param text the verse
   * @param around the verse with the two before and after it
   * @param pool how many verses a day's verse is picked from
   */
  record Daily(
      String date, int id, String ref, String chapter, String text, List<Line> around, int pool) {}

  /**
   * A verse that says something close to another.
   *
   * @param ref where
   * @param text the verse
   */
  record Like(String ref, String text) {}

  /**
   * Verses close to one verse.
   *
   * @param verses the closest first
   */
  record Likes(List<Like> verses) {}
}
