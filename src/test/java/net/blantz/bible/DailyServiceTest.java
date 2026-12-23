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
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import net.blantz.bible.QdrantClient.Verse;
import net.blantz.bible.Views.Daily;
import net.blantz.bible.Views.Like;
import net.blantz.bible.Views.Line;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DailyServiceTest {

  private static final LocalDate DATE = LocalDate.of(2026, 12, 14);
  private static final int POOL = 2758;

  private final QdrantClient qdrant = mock(QdrantClient.class);
  private final Clock clock = mock(Clock.class);
  private final DailyService daily = new DailyService(qdrant, CANON, clock);

  private void todayIs(final LocalDate date) {
    when(clock.instant()).thenReturn(date.atTime(0, 5).toInstant(ZoneOffset.UTC));
  }

  /** Every verse asked for, except these: "verse 7". */
  private void wordsExcept(final Set<Integer> missing) throws Exception {
    when(qdrant.words(anyCollection()))
        .thenAnswer(
            call -> {
              final Map<Integer, Verse> words = new HashMap<>();
              for (final Integer id : call.<Collection<Integer>>getArgument(0)) {
                if (!missing.contains(id)) words.put(id, new Verse("verse " + id, "modern " + id));
              }
              return words;
            });
  }

  @BeforeEach
  void setUp() throws Exception {
    when(qdrant.dailyCount()).thenReturn(POOL);
    when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    todayIs(DATE);
    wordsExcept(Set.of());
  }

  private static int place(final LocalDate date) {
    return (int) Math.floorMod(DailyService.mix(date.toEpochDay()), (long) POOL);
  }

  @Test
  void theDatePicksTheVerseAndItComesWithTheVersesAroundIt() throws Exception {
    when(qdrant.daily(place(DATE))).thenReturn(OptionalInt.of(JOHN_3_16));

    final Daily day = daily.on(DATE);

    assertThat(day)
        .isEqualTo(
            new Daily(
                "2026-12-14",
                JOHN_3_16,
                "John 3:16",
                "John 3",
                "verse 26136",
                List.of(
                    new Line("14", "verse 26134", false, null),
                    new Line("15", "verse 26135", false, null),
                    new Line("16", "verse 26136", true, null),
                    new Line("17", "verse 26137", false, null),
                    new Line("18", "verse 26138", false, null)),
                POOL));
  }

  @Test
  void theSameDayIsTheSameVerseAndThePoolIsCountedOnce() throws Exception {
    when(qdrant.daily(anyInt())).thenReturn(OptionalInt.of(JOHN_3_16));

    daily.on(DATE);
    daily.on(DATE);
    daily.on(DATE.plusDays(1));

    verify(qdrant, times(1)).dailyCount();
    verify(qdrant, times(2)).daily(place(DATE));
    verify(qdrant).daily(place(DATE.plusDays(1)));
    assertThat(place(DATE)).isNotEqualTo(place(DATE.plusDays(1))).isBetween(0, POOL - 1);
    assertThat(place(LocalDate.of(1900, 1, 1))).isBetween(0, POOL - 1);
    // SplitMix64's own values: a change to the mixing would move every day's verse.
    assertThat(DailyService.mix(1)).isEqualTo(-2_152_535_657_050_944_081L);
    assertThat(DailyService.mix(20_801)).isEqualTo(5_978_926_814_410_453_825L);
  }

  @Test
  void theVersesAroundStayInsideTheChapter() throws Exception {
    when(qdrant.daily(anyInt())).thenReturn(OptionalInt.of(31), OptionalInt.of(30));

    assertThat(daily.on(DATE).around()).extracting(Line::n).containsExactly("1", "2", "3");
    assertThat(daily.on(DATE).around()).extracting(Line::n).containsExactly("29", "30", "31");
  }

  @Test
  void aNeighbourThatIsMissingIsLeftOut() throws Exception {
    when(qdrant.daily(anyInt())).thenReturn(OptionalInt.of(JOHN_3_16));
    wordsExcept(Set.of(JOHN_3_16 - 1));

    assertThat(daily.on(DATE).around()).extracting(Line::n).containsExactly("14", "16", "17", "18");
  }

  @Test
  void aCollectionWithoutTheVerseOrWithoutVersesOfTheDayIsAnError() throws Exception {
    when(qdrant.daily(anyInt())).thenReturn(OptionalInt.of(JOHN_3_16), OptionalInt.empty());
    wordsExcept(Set.of(JOHN_3_16));
    assertThatThrownBy(() -> daily.on(DATE))
        .isInstanceOf(IOException.class)
        .hasMessage("Verse 26136 is not in the collection");
    assertThatThrownBy(() -> daily.on(DATE))
        .isInstanceOf(IOException.class)
        .hasMessageStartingWith("No verse of the day ");

    when(qdrant.dailyCount()).thenReturn(0);
    assertThatThrownBy(() -> new DailyService(qdrant, CANON).on(DATE))
        .isInstanceOf(IOException.class)
        .hasMessage("The collection has no verses of the day");
  }

  @Test
  void todaysVerseIsPickedOnceInTheEarlyHoursAndKeptAllDay() throws Exception {
    final LocalDate next = DATE.plusDays(1);
    when(qdrant.daily(place(DATE))).thenReturn(OptionalInt.of(JOHN_3_16));
    when(qdrant.daily(place(next))).thenReturn(OptionalInt.of(31));

    daily.pick();
    todayIs(next); // midnight has passed, the pick has not run yet
    assertThat(daily.today().ref()).isEqualTo("John 3:16");
    assertThat(daily.today().date()).isEqualTo("2026-12-14");
    verify(qdrant, times(1)).daily(anyInt());

    daily.pick();
    assertThat(daily.today().ref()).isEqualTo("Genesis 2:1");
    assertThat(daily.today().date()).isEqualTo("2026-12-15");
    verify(qdrant, times(2)).daily(anyInt());
  }

  @Test
  void beforeTheFirstPickTheFirstReaderHasTheVersePicked() throws Exception {
    when(qdrant.daily(place(DATE))).thenReturn(OptionalInt.of(JOHN_3_16));

    assertThat(daily.today().ref()).isEqualTo("John 3:16");
    assertThat(daily.today().ref()).isEqualTo("John 3:16");
    verify(qdrant, times(1)).daily(anyInt());
  }

  @Test
  void aPickThatFailsDropsTheOldVerseSoTheNextReaderHasItPicked() throws Exception {
    when(qdrant.daily(anyInt()))
        .thenReturn(OptionalInt.of(JOHN_3_16))
        .thenThrow(new IOException("Qdrant error: HTTP 500"))
        .thenReturn(OptionalInt.of(31));

    daily.pick();
    daily.pick();
    assertThat(daily.today().ref()).isEqualTo("Genesis 2:1");
  }

  @Test
  void aPickThatIsInterruptedKeepsTheVerseAndTheInterrupt() throws Exception {
    when(qdrant.daily(anyInt()))
        .thenReturn(OptionalInt.of(JOHN_3_16))
        .thenThrow(new InterruptedException("shutting down"));

    daily.pick();
    daily.pick();

    assertThat(Thread.interrupted()).isTrue();
    assertThat(daily.today().ref()).isEqualTo("John 3:16");
  }

  @Test
  void runsByTheMachinesOwnClock() {
    assertThat(new DailyService(qdrant, CANON)).isNotNull();
  }

  @Test
  void versesLikeOneAreFromElsewhereAndNotBesideEachOther() throws Exception {
    // Itself, its neighbours (within three verses), then verses elsewhere; 5003 is beside 5000.
    when(qdrant.like(JOHN_3_16, 40))
        .thenReturn(
            List.of(
                JOHN_3_16,
                JOHN_3_16 + 3,
                JOHN_3_16 - 1,
                5000,
                5003,
                JOHN_3_16 + 4,
                30,
                31,
                9000,
                9500));
    wordsExcept(Set.of(30));

    assertThat(daily.like(JOHN_3_16).verses())
        .containsExactly(
            new Like(CANON.ref(5000), "verse 5000"),
            new Like("John 3:20", "verse 26140"),
            new Like("Genesis 2:1", "verse 31"));
  }

  @Test
  void aVerseThatDoesNotExistHasNoneLikeIt() throws Exception {
    when(qdrant.like(0, 40)).thenReturn(List.of(5000));
    assertThat(daily.like(0).verses()).hasSize(1);
    assertThat(daily.like(-1).verses()).isEmpty();
    assertThat(daily.like(CANON.size()).verses()).isEmpty();
    verify(qdrant, never()).like(-1, 40);
    verify(qdrant, never()).like(CANON.size(), 40);
  }
}
