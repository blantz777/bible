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
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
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
import java.util.List;
import java.util.Map;
import net.blantz.appcommons.testing.TestNet;
import net.blantz.bible.QdrantClient.Found;
import net.blantz.bible.QdrantClient.Verse;
import net.blantz.bible.QdrantClient.Wording;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class QdrantClientTest {

  private static final String BASE = "/collections/bible/points";
  private static final float[] QUESTION = {0.5f, 1f};
  private static final String VERSES = "{\"key\":\"kind\",\"match\":{\"value\":\"verse\"}}";

  private WireMockServer server;
  private QdrantClient qdrant;

  @BeforeEach
  void setUp() {
    server = new WireMockServer(options().bindAddress(TestNet.LOOPBACK).dynamicPort());
    server.start();
    qdrant = new QdrantClient(Fixtures.props(url(), "s3cret"));
  }

  @AfterEach
  void tearDown() {
    server.stop();
  }

  private String url() {
    return "http://" + TestNet.LOOPBACK + ":" + server.port();
  }

  private static String result(final String json) {
    return "{\"result\":" + json + ",\"status\":\"ok\"}";
  }

  @Test
  void runsAQuestionsSearchesInOneRequest() throws Exception {
    server.stubFor(
        post(BASE + "/query/batch")
            .willReturn(
                okJson(
                    result(
                        "[{\"points\":[{\"id\":7,\"score\":0.9},{\"id\":3,\"score\":0.8}]},"
                            + "{\"points\":[{\"id\":1000002,\"score\":0.7,"
                            + "\"payload\":{\"first\":4,\"last\":7}}]},"
                            + "{\"points\":[]},{\"points\":[{\"id\":5}]}]"))));

    final List<List<Found>> found =
        qdrant.run(
            List.of(
                qdrant.verses(QUESTION, Wording.KJV, 40),
                qdrant.passages(QUESTION, Wording.WEB, 40),
                qdrant.withWords(QUESTION, Wording.WEB, "text", "be anxious", 40),
                qdrant.among(QUESTION, Wording.KJV, List.of(4, 5))));

    assertThat(found)
        .containsExactly(
            List.of(new Found(7, 7), new Found(3, 3)),
            List.of(new Found(4, 7)),
            List.of(),
            List.of(new Found(5, 5)));
    server.verify(
        postRequestedFor(urlEqualTo(BASE + "/query/batch"))
            .withHeader("api-key", equalTo("s3cret"))
            .withHeader("Content-Type", equalTo("application/json"))
            .withRequestBody(
                equalToJson(
                    "{\"searches\":["
                        + "{\"using\":\"kjv\",\"limit\":40,\"query\":[0.5,1.0],"
                        + "\"filter\":{\"must\":["
                        + VERSES
                        + "]}},"
                        + "{\"using\":\"web\",\"limit\":40,\"query\":[0.5,1.0],"
                        + "\"filter\":{\"must\":[{\"key\":\"kind\",\"match\":{\"value\":\"passage\"}}]},"
                        + "\"with_payload\":[\"first\",\"last\"]},"
                        + "{\"using\":\"web\",\"limit\":40,\"query\":[0.5,1.0],"
                        + "\"filter\":{\"must\":[{\"key\":\"modern\",\"match\":{\"text\":\"be anxious\"}}]}},"
                        + "{\"using\":\"kjv\",\"limit\":2,\"query\":[0.5,1.0],"
                        + "\"filter\":{\"must\":[{\"has_id\":[4,5]}]}}]}")));
  }

  @Test
  void searchesByWordsAloneWithNoQuestionToBeCloseTo() throws Exception {
    server.stubFor(
        post(BASE + "/query/batch")
            .willReturn(okJson(result("[{\"points\":[{\"id\":9}]},{\"points\":[]}]"))));

    final List<List<Found>> found =
        qdrant.run(
            List.of(
                qdrant.havingWords(Wording.KJV, "phrase", "still small voice", 5),
                qdrant.havingWords(Wording.WEB, "text", "be anxious", 40)));

    assertThat(found).containsExactly(List.of(new Found(9, 9)), List.of());
    server.verify(
        postRequestedFor(urlEqualTo(BASE + "/query/batch"))
            .withRequestBody(
                equalToJson(
                    "{\"searches\":[{\"limit\":5,\"filter\":{\"must\":[{\"key\":\"text\","
                        + "\"match\":{\"phrase\":\"still small voice\"}}]}},"
                        + "{\"limit\":40,\"filter\":{\"must\":[{\"key\":\"modern\","
                        + "\"match\":{\"text\":\"be anxious\"}}]}}]}")));
  }

  @Test
  void searchesTheKingJamesWordsAsAPhrase() throws Exception {
    server.stubFor(post(BASE + "/query/batch").willReturn(okJson(result("[{\"points\":[]}]"))));

    qdrant.run(List.of(qdrant.withWords(QUESTION, Wording.KJV, "phrase", "still small voice", 5)));

    server.verify(
        postRequestedFor(urlEqualTo(BASE + "/query/batch"))
            .withRequestBody(
                equalToJson(
                    "{\"searches\":[{\"using\":\"kjv\",\"limit\":5,\"query\":[0.5,1.0],"
                        + "\"filter\":{\"must\":[{\"key\":\"text\","
                        + "\"match\":{\"phrase\":\"still small voice\"}}]}}]}")));
  }

  @Test
  void findsTheVersesClosestToAVerse() throws Exception {
    server.stubFor(
        post(BASE + "/query")
            .willReturn(okJson(result("{\"points\":[{\"id\":26136},{\"id\":9}]}"))));

    assertThat(qdrant.like(26_136, 40)).containsExactly(26_136, 9);

    server.verify(
        postRequestedFor(urlEqualTo(BASE + "/query"))
            .withRequestBody(
                equalToJson(
                    "{\"query\":26136,\"limit\":40,\"using\":\"kjv\",\"filter\":{\"must\":["
                        + VERSES
                        + "]}}")));
  }

  @Test
  void readsVersesWordsInBothWordings() throws Exception {
    server.stubFor(
        post(BASE)
            .willReturn(
                okJson(
                    result(
                        "[{\"id\":1,\"payload\":{\"text\":\"Jesus wept.\",\"modern\":\"Jesus wept!\"}},"
                            + "{\"id\":2,\"payload\":{\"text\":\"Then said the Jews\"}}]"))));

    assertThat(qdrant.words(List.of(1, 2, 3)))
        .isEqualTo(
            Map.of(
                1,
                new Verse("Jesus wept.", "Jesus wept!"),
                2,
                new Verse("Then said the Jews", "")));

    server.verify(
        postRequestedFor(urlEqualTo(BASE))
            .withRequestBody(
                equalToJson(
                    "{\"ids\":[1,2,3],\"with_vector\":false,\"with_payload\":[\"text\",\"modern\"]}")));
  }

  @Test
  void noVersesAskedForIsNoRequest() throws Exception {
    assertThat(qdrant.words(List.of())).isEmpty();
    assertThat(server.getAllServeEvents()).isEmpty();
  }

  @Test
  void countsTheVersesOfTheDayAndFindsOneByItsPlace() throws Exception {
    server.stubFor(post(BASE + "/count").willReturn(okJson(result("{\"count\":2758}"))));
    server.stubFor(
        post(BASE + "/scroll")
            .willReturn(okJson(result("{\"points\":[{\"id\":14237}],\"next_page_offset\":null}"))));

    assertThat(qdrant.dailyCount()).isEqualTo(2758);
    assertThat(qdrant.daily(12)).hasValue(14_237);

    server.verify(
        postRequestedFor(urlEqualTo(BASE + "/count"))
            .withRequestBody(
                equalToJson(
                    "{\"exact\":true,\"filter\":{\"must\":[{\"key\":\"daily_no\","
                        + "\"range\":{\"gte\":0}}]}}")));
    server.verify(
        postRequestedFor(urlEqualTo(BASE + "/scroll"))
            .withRequestBody(
                equalToJson(
                    "{\"limit\":1,\"with_payload\":false,\"filter\":{\"must\":[{\"key\":\"daily_no\","
                        + "\"match\":{\"value\":12}}]}}")));
  }

  @Test
  void aPlaceNoVerseHasIsNone() throws Exception {
    server.stubFor(post(BASE + "/scroll").willReturn(okJson(result("{\"points\":[]}"))));

    assertThat(qdrant.daily(99_999)).isEmpty();
  }

  @Test
  void sendsNoKeyWhenThereIsNone() throws Exception {
    server.stubFor(post(BASE + "/count").willReturn(okJson(result("{\"count\":1}"))));

    new QdrantClient(Fixtures.props(url(), " ")).dailyCount();

    server.verify(postRequestedFor(urlEqualTo(BASE + "/count")).withHeader("api-key", absent()));
  }

  @Test
  void aRefusalIsAnError() {
    server.stubFor(post(BASE + "/count").willReturn(aResponse().withStatus(401)));

    assertThatThrownBy(() -> qdrant.dailyCount())
        .isInstanceOf(IOException.class)
        .hasMessage("Qdrant error: HTTP 401");
  }
}
