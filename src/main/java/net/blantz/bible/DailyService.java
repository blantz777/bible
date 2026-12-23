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
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import net.blantz.bible.Canon.Range;
import net.blantz.bible.QdrantClient.Verse;
import net.blantz.bible.Views.Daily;
import net.blantz.bible.Views.Like;
import net.blantz.bible.Views.Likes;
import net.blantz.bible.Views.Line;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * The verse of the day. The date itself picks it from the verses the loader marked as fit to stand
 * alone, so any day can be shown again and nothing is stored. Today's verse is picked once a day,
 * in the early hours ({@code bible.daily-cron}), and kept until the next pick: everyone sees the
 * same verse all day, whatever their own clock says.
 */
@Service
public class DailyService {

  /** How many verses either side of the day's verse are shown with it. */
  static final int AROUND = 2;

  static final int LIKES = 4;

  /** A verse this near another one that is already shown says the same thing again. */
  private static final int NEAR = 3;

  private static final int CANDIDATES = 40;

  private static final Logger LOG = LoggerFactory.getLogger(DailyService.class);

  private final QdrantClient qdrant;
  private final Canon canon;
  private final Clock clock;
  private final AtomicReference<Daily> picked = new AtomicReference<>();
  private volatile int pool;

  @Autowired
  public DailyService(final QdrantClient qdrant, final Canon canon) {
    // This machine's own zone, on purpose: the pick's cron runs by the same clock.
    this(qdrant, canon, Clock.system(ZoneId.systemDefault()));
  }

  DailyService(final QdrantClient qdrant, final Canon canon, final Clock clock) {
    this.qdrant = qdrant;
    this.canon = canon;
    this.clock = clock;
  }

  /**
   * Picks today's verse: once a day, in the early hours. If the collection can't be reached, the
   * old verse is dropped and the first reader of the day has it picked ({@link #today}).
   */
  @Scheduled(cron = "${bible.daily-cron:0 5 0 * * *}")
  public void pick() {
    try {
      final Daily day = on(LocalDate.now(clock));
      picked.set(day);
      LOG.info("Verse of the day for {}: {}", day.date(), day.ref());
    } catch (final IOException e) {
      picked.set(null);
      LOG.warn("No verse of the day picked: {}", e.toString());
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /**
   * The verse of the day: the one the early-hours pick chose. Before the first pick (the app has
   * just started) or after one that failed, it is picked now.
   *
   * @throws IOException if Qdrant can't be reached or has no verses of the day
   * @throws InterruptedException if interrupted while waiting
   */
  public Daily today() throws IOException, InterruptedException {
    final Daily kept = picked.get();
    if (kept != null) return kept;
    final Daily day = on(LocalDate.now(clock));
    picked.compareAndSet(null, day);
    return day;
  }

  /**
   * A day's verse, with the verses around it.
   *
   * @throws IOException if Qdrant can't be reached or has no verses of the day
   * @throws InterruptedException if interrupted while waiting
   */
  public Daily on(final LocalDate date) throws IOException, InterruptedException {
    if (pool == 0) pool = qdrant.dailyCount();
    if (pool == 0) throw new IOException("The collection has no verses of the day");
    final int place = (int) Math.floorMod(mix(date.toEpochDay()), (long) pool);
    final int id =
        qdrant.daily(place).orElseThrow(() -> new IOException("No verse of the day " + place));
    final Range chapter = canon.chapterOf(id);
    final List<Integer> ids =
        IntStream.rangeClosed(
                Math.max(chapter.first(), id - AROUND), Math.min(chapter.last(), id + AROUND))
            .boxed()
            .toList();
    final Map<Integer, Verse> words = qdrant.words(ids);
    final List<Line> around = new ArrayList<>();
    for (final int i : ids) {
      final Verse v = words.get(i);
      if (v != null) around.add(new Line(String.valueOf(canon.verse(i)), v.text(), i == id, null));
    }
    final Verse verse = words.get(id);
    if (verse == null) throw new IOException("Verse " + id + " is not in the collection");
    return new Daily(
        date.toString(), id, canon.ref(id), canon.chapterRef(id), verse.text(), around, pool);
  }

  /**
   * Verses elsewhere that say something close to one verse.
   *
   * @throws IOException if Qdrant can't be reached
   * @throws InterruptedException if interrupted while waiting
   */
  public Likes like(final int id) throws IOException, InterruptedException {
    if (id < 0 || id >= canon.size()) return new Likes(List.of());
    final List<Integer> picked = new ArrayList<>();
    for (final int candidate : qdrant.like(id, CANDIDATES)) {
      final boolean near = near(id, candidate) || picked.stream().anyMatch(p -> near(p, candidate));
      if (!near && picked.size() < LIKES) picked.add(candidate);
    }
    final Map<Integer, Verse> words = qdrant.words(picked);
    final List<Like> likes = new ArrayList<>();
    for (final int i : picked) {
      final Verse v = words.get(i);
      if (v != null) likes.add(new Like(canon.ref(i), v.text()));
    }
    return new Likes(likes);
  }

  private boolean near(final int a, final int b) {
    return canon.sameChapter(a, b) && Math.abs(a - b) <= NEAR;
  }

  /**
   * A day's number scattered over all the longs (SplitMix64), so neighbouring days differ widely.
   */
  static long mix(final long day) {
    long z = day * 0x9E3779B97F4A7C15L;
    z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
    z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
    return z ^ (z >>> 31);
  }
}
