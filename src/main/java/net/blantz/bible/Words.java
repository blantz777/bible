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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** A question or a name as plain words. */
final class Words {

  /** Words a search by words leaves out: they are in nearly every verse or in none. */
  static final Set<String> LITTLE =
      Set.of(
          "a", "an", "the", "of", "and", "or", "to", "in", "on", "for", "is", "are", "be", "was",
          "it", "that", "this", "with", "as", "at", "by", "from", "what", "does", "do", "say",
          "says", "about", "bible", "verse", "verses", "how", "i", "my", "me", "we", "you", "when",
          "where", "who", "why", "which", "there", "can", "should");

  private static final Set<String> ARTICLES = Set.of("the", "a", "an");

  private Words() {}

  /**
   * The words of a text: no capitals, a curly apostrophe as a straight one, none at a word's ends.
   */
  static List<String> of(final String text) {
    final List<String> out = new ArrayList<>();
    for (final String w : text.toLowerCase(Locale.ROOT).replace('’', '\'').split("[^a-z']+", -1)) {
      final String trimmed = w.replaceAll("^'+|'+$", "");
      if (!trimmed.isEmpty()) out.add(trimmed);
    }
    return out;
  }

  /** The words a verse must have to count as having the question's words. */
  static List<String> wanted(final String question) {
    return of(question).stream().filter(w -> !LITTLE.contains(w)).distinct().toList();
  }

  /**
   * A name or a question for matching one inside the other: no capitals, no apostrophes, no "the",
   * a space before, between and after its words. " lords prayer " is in " what is lords prayer ".
   */
  static String plain(final String text) {
    final StringBuilder out = new StringBuilder(" ");
    final String bare = text.toLowerCase(Locale.ROOT).replace("’", "").replace("'", "");
    for (final String w : bare.split("[^a-z0-9]+", -1)) {
      if (!w.isEmpty() && !ARTICLES.contains(w)) out.append(w).append(' ');
    }
    return out.toString();
  }
}
