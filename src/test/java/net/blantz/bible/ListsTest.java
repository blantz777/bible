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
import static net.blantz.bible.Fixtures.stream;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.UncheckedIOException;
import net.blantz.bible.Canon.Range;
import net.blantz.bible.Lists.Named;
import net.blantz.bible.Lists.Topic;
import org.junit.jupiter.api.Test;

class ListsTest {

  private static final String NAMES =
      "# Left out\tLuke 15\tleft out\n"
          + "\n"
          + "The Prodigal Son\tLuke 15:11-32\tprodigal son||lost son\n"
          + "The Lost Sheep\tLuke 15:3-7\tlost sheep\n"
          + "The Lost Coin\tLuke 15:8-10\tlost coin|the lost\n"
          + "Nowhere\tLuke 99\tnowhere\n"
          + "only two fields\tLuke 15\n";

  private static final String TOPICS =
      "# title, words, passages\n"
          + "Worry\tworry|anxious|be anxious\tJohn 3:16;Nowhere 1;Genesis 2\n"
          + "Money\tmoney|anxious about money\tJohn 3:17\n"
          + "Lost\tlost\tNowhere 1\n";

  private final Lists lists = new Lists(CANON, stream(NAMES), stream(TOPICS));

  @Test
  void theAppsOwnListsAllPointSomewhere() {
    final Lists own = new Lists(CANON);
    assertThat(own.sizes()).containsExactly(98, 48);
    final Named son = own.namedIn("the prodigal son").get(0);
    assertThat(son.title()).isEqualTo("The Prodigal Son");
    assertThat(CANON.ref(son.range())).isEqualTo("Luke 15:11-32");
    assertThat(own.topicIn("worry")).map(Topic::title).contains("Worry");
  }

  @Test
  void leavesOutCommentsBadLinesAndWhatPointsNowhere() {
    assertThat(lists.sizes()).containsExactly(3, 2);
    final Topic worry = lists.topicIn("worry").orElseThrow();
    assertThat(worry.passages())
        .containsExactly(new Range(JOHN_3_16, JOHN_3_16), new Range(31, 55));
    assertThat(worry.words()).containsExactly(" worry ", " anxious ", " be anxious ");
    assertThat(lists.namedIn("the Prodigal Son").get(0).names())
        .containsExactly(" prodigal son ", " lost son ");
  }

  @Test
  void findsAStoryByAnyOfItsNamesTheLongestNameFirstTwoAtMost() {
    assertThat(lists.namedIn("who was the lost son?"))
        .extracting(Named::title)
        .containsExactly("The Prodigal Son", "The Lost Coin");
    assertThat(lists.namedIn("lost sheep, lost coin, lost son"))
        .extracting(Named::title)
        .containsExactly("The Lost Sheep", "The Lost Coin");
    assertThat(lists.namedIn("love thy neighbour")).isEmpty();
  }

  @Test
  void aQuestionsTopicIsTheOneWithTheLongestWordsInIt() {
    assertThat(lists.topicIn("I am anxious")).map(Topic::title).contains("Worry");
    assertThat(lists.topicIn("I am anxious about money")).map(Topic::title).contains("Money");
    assertThat(lists.topicIn("money, and be anxious")).map(Topic::title).contains("Worry");
    // Words of the same length: the topic listed first.
    assertThat(lists.topicIn("money and worry")).map(Topic::title).contains("Worry");
    assertThat(lists.namedIn("left out")).isEmpty();
    assertThat(lists.topicIn("lost")).isEmpty();
    assertThat(lists.topicIn("moneyed")).isEmpty();
  }

  @Test
  void aListThatCannotBeReadStopsTheApp() {
    assertThatThrownBy(() -> new Lists(CANON, Fixtures.broken(), stream(TOPICS)))
        .isInstanceOf(UncheckedIOException.class);
  }
}
