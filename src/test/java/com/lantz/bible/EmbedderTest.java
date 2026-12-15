package com.lantz.bible;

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
import com.lantz.appcommons.testing.TestNet;
import java.io.IOException;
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
