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
    assertThat(props.embedKey()).isEmpty();
    assertThat(props.embedInstruction())
        .isEqualTo(
            "Instruct: Given a question or a topic, retrieve Bible verses that speak to it\n"
                + "Query: ");
    assertThat(props.namedShown()).isEqualTo(30);
    assertThat(props.topicShown()).isEqualTo(12);
    assertThat(props.topicPassages()).isEqualTo(5);
  }
}
