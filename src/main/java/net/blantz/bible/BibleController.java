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

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The page's API: a day's verse, verses like one, and a search. */
@RestController
@RequestMapping("/api")
public class BibleController {

  /** A question longer than this is cut: nobody types more, and the embedder reads every word. */
  static final int LONGEST_QUESTION = 300;

  private static final Logger LOG = LoggerFactory.getLogger(BibleController.class);

  /** Does the work of one request; Qdrant or the embedder may fail it. */
  @FunctionalInterface
  interface Asked {
    Object answer() throws IOException, InterruptedException;
  }

  private final DailyService daily;
  private final SearchService search;

  public BibleController(final DailyService daily, final SearchService search) {
    this.daily = daily;
    this.search = search;
  }

  /**
   * The verse of the day (picked in the early hours), or the verse of {@code date} (2026-12-14).
   */
  @GetMapping("/today")
  public ResponseEntity<Object> today(@RequestParam(required = false) final @Nullable String date)
      throws InterruptedException {
    if (date == null || date.isBlank()) return answer(daily::today);
    final LocalDate day;
    try {
      day = LocalDate.parse(date);
    } catch (final DateTimeParseException e) {
      return error(HttpStatus.BAD_REQUEST, "That is not a date. Write it like 2026-12-14.");
    }
    return answer(() -> daily.on(day));
  }

  /** Verses elsewhere that say something close to the verse with this id. */
  @GetMapping("/like")
  public ResponseEntity<Object> like(@RequestParam final int id) throws InterruptedException {
    return answer(() -> daily.like(id));
  }

  /** A search: a reference, words in quotes, or a question in the asker's own words. */
  @GetMapping("/search")
  public ResponseEntity<Object> search(@RequestParam(defaultValue = "") final String q)
      throws InterruptedException {
    final String question = q.substring(0, Math.min(q.length(), LONGEST_QUESTION));
    return answer(() -> search.search(question));
  }

  private static ResponseEntity<Object> answer(final Asked work) throws InterruptedException {
    try {
      return ResponseEntity.ok(work.answer());
    } catch (final IOException e) {
      LOG.warn("No answer: {}", e.toString());
      return error(
          HttpStatus.SERVICE_UNAVAILABLE,
          "The Bible can\u2019t be reached right now. Try again in a moment.");
    }
  }

  private static ResponseEntity<Object> error(final HttpStatus status, final String message) {
    return ResponseEntity.status(status).body(Map.of("error", message));
  }
}
