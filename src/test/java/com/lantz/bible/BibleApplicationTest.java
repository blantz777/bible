package com.lantz.bible;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

// Given here, not by @DynamicPropertySource: the imports of application.properties are resolved
// before a dynamic property exists, and the test must not read this machine's cluster file or
// secrets.
@SpringBootTest(
    properties = {
      "cluster.config=/nonexistent/cluster.properties",
      "cluster.secrets=/nonexistent/ai-secrets/"
    })
class BibleApplicationTest {

  @Autowired private BibleController controller;
  @Autowired private BibleProperties props;
  @Autowired private Canon canon;
  @Autowired private Lists lists;

  @Test
  void startsWithTheWholeBiblesNumberingAndItsLists() {
    assertThat(controller).isNotNull();
    assertThat(canon.size()).isEqualTo(31_102);
    assertThat(lists.sizes()).containsExactly(98, 48);
  }

  @Test
  void theVersesComeFromTheClustersQdrantAndQuestionsGoToItsEmbedder() {
    assertThat(props.qdrantUrl()).isEqualTo("http://10.0.0.254:6333");
    assertThat(props.qdrantApiKey()).isEmpty();
    assertThat(props.collection()).isEqualTo("bible");
    assertThat(props.timeoutSeconds()).isEqualTo(15);
    assertThat(props.embedUrl()).isEqualTo("http://localhost:8090/embed");
    assertThat(props.embedInstruction())
        .isEqualTo(
            "Instruct: Given a question or a topic, retrieve Bible verses that speak to it\n"
                + "Query: ");
    assertThat(props.namedShown()).isEqualTo(30);
    assertThat(props.topicShown()).isEqualTo(12);
    assertThat(props.topicPassages()).isEqualTo(5);
  }
}
