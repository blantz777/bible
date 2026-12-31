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

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RecentTest {

  private final long[] clock = {5_000};

  private Recent<String> recent(final int most) {
    return new Recent<>(most, 100, () -> clock[0]);
  }

  @Test
  void keepsAnAnswerUntilItsTimeHasPassedThenForgetsIt() {
    final Recent<String> recent = recent(2);
    assertThat(recent.get("a")).isEmpty();

    recent.put("a", "first");
    clock[0] += 99;
    assertThat(recent.get("a")).contains("first");
    assertThat(recent.size()).isEqualTo(1);

    clock[0] += 1;
    assertThat(recent.get("a")).isEmpty();
    assertThat(recent.size()).isZero();
  }

  @Test
  void aNewAnswerTakesTheOldOnesPlaceAndStartsItsTimeAgain() {
    final Recent<String> recent = recent(2);
    recent.put("a", "first");
    clock[0] += 60;
    recent.put("a", "second");
    clock[0] += 60;

    assertThat(recent.get("a")).contains("second");
    assertThat(recent.size()).isEqualTo(1);
  }

  @Test
  void whenThereIsOneTooManyTheOneUnaskedForLongestGoes() {
    final Recent<String> recent = recent(2);
    recent.put("a", "1");
    recent.put("b", "2");
    assertThat(recent.get("a")).contains("1");
    recent.put("c", "3");

    assertThat(recent.size()).isEqualTo(2);
    assertThat(recent.get("b")).isEmpty();
    assertThat(recent.get("a")).contains("1");
    assertThat(recent.get("c")).contains("3");
  }

  @Test
  void holdingNoneKeepsNothing() {
    final Recent<String> recent = recent(0);
    recent.put("a", "1");

    assertThat(recent.size()).isZero();
    assertThat(recent.get("a")).isEmpty();
  }
}
