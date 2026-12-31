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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import net.blantz.bible.Views.Daily;
import net.blantz.bible.Views.Likes;
import net.blantz.bible.Views.Search;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class BibleControllerTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
  private static final Map<String, String> UNREACHABLE =
      Map.of("error", "The Bible can’t be reached right now. Try again in a moment.");

  private final DailyService daily = mock(DailyService.class);
  private final SearchService search = mock(SearchService.class);
  private final BibleController controller =
      new BibleController(daily, search, Fixtures.props("http://unused", ""));

  /** A search from this machine itself: never counted. */
  private ResponseEntity<Object> ask(final String q) throws Exception {
    return controller.search(q, new MockHttpServletRequest());
  }

  /** A search the reverse proxy passed on from an address. */
  private ResponseEntity<Object> askFrom(final String address) throws Exception {
    final MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader("X-Forwarded-For", address);
    return controller.search("worry", request);
  }

  private static Daily day(final LocalDate date) {
    return new Daily(date.toString(), 1, "Genesis 1:2", "Genesis 1", "text", List.of(), 10);
  }

  @Test
  void givesTodaysVerseOrTheVerseOfADay() throws Exception {
    final LocalDate other = LocalDate.of(2026, 1, 31);
    when(daily.today()).thenReturn(day(TODAY));
    when(daily.on(other)).thenReturn(day(other));

    assertThat(controller.today(null).getBody()).isEqualTo(day(TODAY));
    assertThat(controller.today(" ").getBody()).isEqualTo(day(TODAY));
    final ResponseEntity<Object> asked = controller.today("2026-01-31");
    assertThat(asked.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(asked.getBody()).isEqualTo(day(other));
  }

  @Test
  void whatIsNotADateIsRefused() throws Exception {
    final ResponseEntity<Object> res = controller.today("next tuesday");

    assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(res.getBody())
        .isEqualTo(Map.of("error", "That is not a date. Write it like 2026-12-14."));
  }

  @Test
  void saysSoWhenTheCollectionCannotBeReached() throws Exception {
    when(daily.today()).thenThrow(new IOException("Qdrant error: HTTP 500"));
    when(daily.on(TODAY)).thenThrow(new IOException("Qdrant error: HTTP 500"));
    when(daily.like(7)).thenThrow(new IOException("timed out"));
    when(search.search("worry")).thenThrow(new IOException("Embedding error: HTTP 503"));

    for (final ResponseEntity<Object> res :
        List.of(
            controller.today(null),
            controller.today("2026-12-14"),
            controller.like(7),
            ask("worry"))) {
      assertThat(res.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
      assertThat(res.getBody()).isEqualTo(UNREACHABLE);
    }
  }

  @Test
  void givesVersesLikeOne() throws Exception {
    final Likes likes = new Likes(List.of(new Views.Like("John 3:36", "He that believeth")));
    when(daily.like(26_136)).thenReturn(likes);

    assertThat(controller.like(26_136).getBody()).isEqualTo(likes);
  }

  @Test
  void searchesAndCutsAQuestionThatIsTooLong() throws Exception {
    final Search found = new Search("search", false, List.of());
    when(search.search("worry")).thenReturn(found);
    assertThat(ask("worry").getBody()).isEqualTo(found);

    final String longest = "a".repeat(BibleController.LONGEST_QUESTION);
    ask(longest);
    ask(longest + "bcd");
    ask("abc");
    verify(search).search("abc");
    verify(search, org.mockito.Mockito.times(2)).search(longest);
  }

  @Test
  void oneAddressSearchesOnlySoOftenInAMinuteAndThisMachineAsOftenAsItLikes() throws Exception {
    final Search found = new Search("search", false, List.of());
    when(search.search("worry")).thenReturn(found);

    assertThat(askFrom("203.0.113.7").getBody()).isEqualTo(found);
    assertThat(askFrom("203.0.113.7").getStatusCode()).isEqualTo(HttpStatus.OK);
    final ResponseEntity<Object> third = askFrom("203.0.113.7");
    assertThat(third.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    assertThat(third.getBody())
        .isEqualTo(Map.of("error", "That is a lot of searches. Try again in a minute."));
    verify(search, org.mockito.Mockito.times(2)).search("worry");

    // Another address has its own count; this machine itself has none.
    assertThat(askFrom("203.0.113.8").getStatusCode()).isEqualTo(HttpStatus.OK);
    for (int i = 0; i < 5; i++) {
      assertThat(ask("worry").getStatusCode()).isEqualTo(HttpStatus.OK);
    }
  }
}
