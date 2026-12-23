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

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.io.IOException;
import net.blantz.appcommons.testing.TestNet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EmbedderTest {

  private WireMockServer server;
  private Embedder embedder;

  @BeforeEach
  void setUp() {
    server = new WireMockServer(options().bindAddress(TestNet.LOOPBACK).dynamicPort());
    server.start();
    embedder = new Embedder(Fixtures.props("http://" + TestNet.LOOPBACK + ":" + server.port(), ""));
  }

  @AfterEach
  void tearDown() {
    server.stop();
  }

  @Test
  void asksForAQuestionsVectorWithTheInstructionBeforeIt() throws Exception {
    server.stubFor(post("/embed").willReturn(okJson("[[0.5,-0.25,1]]")));

    assertThat(embedder.embed("worry")).containsExactly(0.5f, -0.25f, 1f);

    server.verify(
        postRequestedFor(urlEqualTo("/embed"))
            .withHeader("Content-Type", equalTo("application/json"))
            .withRequestBody(
                equalToJson("{\"inputs\":[\"Q: worry\"],\"normalize\":true,\"truncate\":true}")));
  }

  @Test
  void sendsNoKeyWhenThereIsNone() throws Exception {
    server.stubFor(post("/embed").willReturn(okJson("[[1]]")));

    embedder.embed("worry");

    server.verify(postRequestedFor(urlEqualTo("/embed")).withoutHeader("Authorization"));
  }

  @Test
  void sendsTheKeyAsABearerTokenWhenThereIsOne() throws Exception {
    server.stubFor(post("/embed").willReturn(okJson("[[1]]")));
    final Embedder keyed =
        new Embedder(
            Fixtures.props("http://" + TestNet.LOOPBACK + ":" + server.port(), "", "s3cret"));

    keyed.embed("worry");

    server.verify(
        postRequestedFor(urlEqualTo("/embed"))
            .withHeader("Authorization", equalTo("Bearer s3cret")));
  }

  @Test
  void aRefusalIsAnError() {
    server.stubFor(post("/embed").willReturn(aResponse().withStatus(503)));

    assertThatThrownBy(() -> embedder.embed("worry"))
        .isInstanceOf(IOException.class)
        .hasMessage("Embedding error: HTTP 503");
  }

  @Test
  void anAnswerWithoutAVectorIsAnError() {
    server.stubFor(post("/embed").willReturn(okJson("[]")));

    assertThatThrownBy(() -> embedder.embed("worry"))
        .isInstanceOf(IOException.class)
        .hasMessage("Embedding error: no vector");
  }
}
