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
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.blantz.bible.Canon.Range;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * What a search knows before it searches: stories known by a name the text may never use ({@code
 * bible/names.tsv}: "prodigal son" is Luke 15:11-32) and subjects with the passages most turned to
 * for them ({@code bible/topics.tsv}: "worry" is Matthew 6:25-34 and four more). Both are written
 * by hand and meant to be edited; a line that points nowhere is logged and left out.
 */
@Component
public class Lists {

  /**
   * A story or passage known by a name.
   *
   * @param title its name as shown
   * @param range its verses
   * @param names the names people type, each as {@link Words#plain}
   */
  public record Named(String title, Range range, List<String> names) {}

  /**
   * A subject people ask about.
   *
   * @param title its name as shown
   * @param words the words that mean it, each as {@link Words#plain}
   * @param passages the passages most turned to for it, the first first
   */
  public record Topic(String title, List<String> words, List<Range> passages) {}

  private static final Logger LOG = LoggerFactory.getLogger(Lists.class);

  /** At most this many stories are shown for one question. */
  private static final int MOST_NAMED = 2;

  private final List<Named> named = new ArrayList<>();
  private final List<Topic> topics = new ArrayList<>();

  /** The lists in the app's own resources. */
  @Autowired
  public Lists(final Canon canon) {
    this(
        canon,
        Lists.class.getResourceAsStream("/bible/names.tsv"),
        Lists.class.getResourceAsStream("/bible/topics.tsv"));
  }

  Lists(final Canon canon, final InputStream names, final InputStream subjects) {
    for (final String[] f : rows(names)) {
      final Optional<Range> range = canon.range(f[1]);
      if (range.isEmpty()) LOG.warn("names.tsv: cannot place \"{}\" ({})", f[1], f[0]);
      range.ifPresent(r -> named.add(new Named(f[0].trim(), r, plain(f[2]))));
    }
    for (final String[] f : rows(subjects)) {
      final List<Range> passages = new ArrayList<>();
      for (final String passage : f[2].split(";", -1)) {
        final Optional<Range> range = canon.range(passage);
        if (range.isEmpty()) LOG.warn("topics.tsv: cannot place \"{}\" ({})", passage, f[0]);
        range.ifPresent(passages::add);
      }
      if (!passages.isEmpty()) topics.add(new Topic(f[0].trim(), plain(f[1]), passages));
    }
    LOG.info("{} stories known by name, {} topics", named.size(), topics.size());
  }

  /** How many stories and how many topics were read. */
  int[] sizes() {
    return new int[] {named.size(), topics.size()};
  }

  /** The stories a question asks for by name: the longest name first, two at most. */
  public List<Named> namedIn(final String question) {
    final String words = Words.plain(question);
    final Map<Named, Integer> found = new HashMap<>();
    for (final Named n : named) {
      for (final String name : n.names()) {
        if (words.contains(name)) found.merge(n, name.length(), Math::max);
      }
    }
    return found.keySet().stream()
        .sorted(
            Comparator.comparingInt((Named n) -> -found.getOrDefault(n, 0))
                .thenComparing(Named::title))
        .limit(MOST_NAMED)
        .toList();
  }

  /** The subject a question is about: the one whose longest word or phrase is in it. */
  public Optional<Topic> topicIn(final String question) {
    final String words = Words.plain(question);
    Topic best = null;
    int length = 0;
    for (final Topic t : topics) {
      for (final String w : t.words()) {
        if (w.length() > length && words.contains(w)) {
          best = t;
          length = w.length();
        }
      }
    }
    return Optional.ofNullable(best);
  }

  /** "a|b|c" as plain words, each for finding inside a question. */
  private static List<String> plain(final String names) {
    return Arrays.stream(names.split("\\|")).map(Words::plain).filter(n -> !n.isBlank()).toList();
  }

  /** A list's lines of three tab-separated fields; comments, empty and malformed lines aside. */
  private static List<String[]> rows(final InputStream file) {
    final List<String[]> rows = new ArrayList<>();
    try (BufferedReader in =
        new BufferedReader(new InputStreamReader(file, StandardCharsets.UTF_8))) {
      for (String line = in.readLine(); line != null; line = in.readLine()) {
        final String[] fields = line.split("\t");
        if (!line.startsWith("#") && fields.length == 3) rows.add(fields);
      }
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
    return rows;
  }
}
