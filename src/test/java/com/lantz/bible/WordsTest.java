package com.lantz.bible;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class WordsTest {

  @Test
  void aTextsWordsHaveNoCapitalsAndNoQuotesAroundThem() {
    assertThat(Words.of("Don’t 'be' ANXIOUS, O ye!"))
        .containsExactly("don't", "be", "anxious", "o", "ye");
    assertThat(Words.of(" ?! ' ")).isEmpty();
  }

  @Test
  void theWordsWantedLeaveOutTheLittleOnesAndRepeats() {
    assertThat(Words.wanted("What does the Bible say about money and more money?"))
        .containsExactly("money", "more");
    assertThat(Words.wanted("what is the")).isEmpty();
  }

  @Test
  void aNameIsMadePlainForFindingItInsideAQuestion() {
    assertThat(Words.plain("The Lord's Prayer")).isEqualTo(" lords prayer ");
    assertThat(Words.plain("what is the lord’s prayer?")).contains(Words.plain("Lord's Prayer"));
    assertThat(Words.plain("An ark, a flood")).isEqualTo(" ark flood ");
    assertThat(Words.plain("")).isEqualTo(" ");
  }
}
