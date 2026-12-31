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

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;

/**
 * The answers to the questions asked most recently, so the same question is not worked out twice.
 * Holds so many at most: when there is one too many, the one unasked for longest goes. An answer is
 * kept only so long, so a collection loaded again shows within that time. Kept in memory: a restart
 * forgets it.
 *
 * @param <V> an answer
 */
final class Recent<V> {

  private record Kept<V>(V answer, long until) {}

  private final int most;
  private final long keep;
  private final LongSupplier now;

  /** In the order asked for: the first is the one unasked for longest. */
  private final Map<String, Kept<V>> kept = new LinkedHashMap<>(16, 0.75f, true);

  /**
   * Creates it.
   *
   * @param most how many answers are held; 0 holds none
   * @param keep how long an answer is kept, in milliseconds
   * @param now the time in milliseconds
   */
  Recent(final int most, final long keep, final LongSupplier now) {
    this.most = most;
    this.keep = keep;
    this.now = now;
  }

  /** The answer kept for a question, if there is one and its time has not passed. */
  Optional<V> get(final String question) {
    synchronized (kept) {
      kept.values().removeIf(k -> now.getAsLong() >= k.until());
      return Optional.ofNullable(kept.get(question)).map(Kept::answer);
    }
  }

  /** Keeps a question's answer, in place of the one it had. */
  void put(final String question, final V answer) {
    synchronized (kept) {
      kept.put(question, new Kept<>(answer, now.getAsLong() + keep));
      final Iterator<String> oldest = kept.keySet().iterator();
      while (kept.size() > most) {
        oldest.next();
        oldest.remove();
      }
    }
  }

  /** How many answers are held. */
  int size() {
    synchronized (kept) {
      return kept.size();
    }
  }
}
