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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import org.springframework.stereotype.Service;

/**
 * Asks Qdrant (REST) for verses and for what is close to a question. The collection has a point per
 * verse (kind "verse", id = its number) and per passage (kind "passage", first and last verse),
 * each with a vector per wording: "kjv" (King James) and "web" (World English Bible).
 */
@Service
public class QdrantClient {

  /** The two wordings: a vector's name, and the payload field with that wording's words. */
  enum Wording {
    KJV("kjv", "text"),
    WEB("web", "modern");

    private final String vector;
    private final String field;

    Wording(final String vector, final String field) {
      this.vector = vector;
      this.field = field;
    }
  }

  /**
   * A verse's words.
   *
   * @param text the King James wording
   * @param modern the World English Bible's, or "" where it has none
   */
  public record Verse(String text, String modern) {}

  /**
   * A point found by a search.
   *
   * @param id the verse's number, or a passage's first verse
   * @param last a passage's last verse; the verse itself for a verse
   */
  public record Found(int id, int last) {}

  private static final String KIND = "kind";
  private static final String VERSE = "verse";
  private static final String DAILY_NO = "daily_no";

  private final BibleProperties props;
  private final ObjectMapper mapper = new ObjectMapper();
  private final HttpClient http;

  public QdrantClient(final BibleProperties props) {
    this.props = props;
    this.http =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
  }

  /** One search of a batch: the closest verses to a question, in one wording. */
  public ObjectNode verses(final float[] question, final Wording wording, final int limit) {
    return search(question, wording, limit, match(KIND, "value", VERSE));
  }

  /** One search of a batch: the closest passages to a question, in one wording. */
  public ObjectNode passages(final float[] question, final Wording wording, final int limit) {
    final ObjectNode search = search(question, wording, limit, match(KIND, "value", "passage"));
    search.putArray("with_payload").add("first").add("last");
    return search;
  }

  /**
   * One search of a batch: the verses that have these words in one wording, the closest to the
   * question first.
   *
   * @param how "text" for every word in any order, "phrase" for the words as written
   */
  public ObjectNode withWords(
      final float[] question,
      final Wording wording,
      final String how,
      final String words,
      final int limit) {
    return search(question, wording, limit, match(wording.field, how, words));
  }

  /**
   * One search of a batch, with no question to be close to: the verses that have these words in one
   * wording, in the Bible's order.
   *
   * @param how "text" for every word in any order, "phrase" for the words as written
   */
  public ObjectNode havingWords(
      final Wording wording, final String how, final String words, final int limit) {
    final ObjectNode search = mapper.createObjectNode().put("limit", limit);
    search.putObject("filter").putArray("must").add(match(wording.field, how, words));
    return search;
  }

  /** One search of a batch: these verses, the closest to the question first. */
  public ObjectNode among(
      final float[] question, final Wording wording, final Collection<Integer> ids) {
    final ObjectNode search = nearest(question, wording, ids.size());
    search.putObject("filter").putArray("must").addObject().set("has_id", mapper.valueToTree(ids));
    return search;
  }

  /**
   * Runs searches in one request.
   *
   * @return each search's points, best first, in the order the searches were given
   * @throws IOException if Qdrant refused, failed or took too long
   * @throws InterruptedException if interrupted while waiting
   */
  public List<List<Found>> run(final List<ObjectNode> searches)
      throws IOException, InterruptedException {
    final ObjectNode body = mapper.createObjectNode();
    body.putArray("searches").addAll(searches);
    final List<List<Found>> all = new ArrayList<>();
    for (final JsonNode answer : post("/points/query/batch", body)) {
      final List<Found> found = new ArrayList<>();
      for (final JsonNode point : answer.path("points")) {
        final JsonNode payload = point.path("payload");
        final int id = point.path("id").asInt();
        found.add(
            payload.has("first")
                ? new Found(payload.path("first").asInt(), payload.path("last").asInt())
                : new Found(id, id));
      }
      all.add(found);
    }
    return all;
  }

  /**
   * The verses closest in meaning to one verse, the closest first.
   *
   * @throws IOException if Qdrant refused, failed or took too long
   * @throws InterruptedException if interrupted while waiting
   */
  public List<Integer> like(final int id, final int limit)
      throws IOException, InterruptedException {
    final ObjectNode body = mapper.createObjectNode().put("query", id).put("limit", limit);
    body.put("using", Wording.KJV.vector);
    body.putObject("filter").putArray("must").add(match(KIND, "value", VERSE));
    final List<Integer> ids = new ArrayList<>();
    post("/points/query", body).path("points").forEach(p -> ids.add(p.path("id").asInt()));
    return ids;
  }

  /**
   * The words of verses.
   *
   * @return each found verse by its number
   * @throws IOException if Qdrant refused, failed or took too long
   * @throws InterruptedException if interrupted while waiting
   */
  public Map<Integer, Verse> words(final Collection<Integer> ids)
      throws IOException, InterruptedException {
    final ObjectNode body = mapper.createObjectNode().put("with_vector", false);
    body.set("ids", mapper.valueToTree(ids));
    body.putArray("with_payload").add("text").add("modern");
    // No verses asked for is no request.
    final JsonNode points = ids.isEmpty() ? MissingNode.getInstance() : post("/points", body);
    final Map<Integer, Verse> verses = new HashMap<>();
    for (final JsonNode point : points) {
      verses.put(point.path("id").asInt(), verse(point));
    }
    return verses;
  }

  /**
   * How many verses can be a verse of the day.
   *
   * @throws IOException if Qdrant refused, failed or took too long
   * @throws InterruptedException if interrupted while waiting
   */
  public int dailyCount() throws IOException, InterruptedException {
    final ObjectNode body = mapper.createObjectNode().put("exact", true);
    final ObjectNode numbered = mapper.createObjectNode().put("key", DAILY_NO);
    numbered.putObject("range").put("gte", 0);
    body.putObject("filter").putArray("must").add(numbered);
    return post("/points/count", body).path("count").asInt();
  }

  /**
   * The verse with this place among the verses of the day (0 is the first).
   *
   * @return the verse's number, or empty when no verse has that place
   * @throws IOException if Qdrant refused, failed or took too long
   * @throws InterruptedException if interrupted while waiting
   */
  public OptionalInt daily(final int place) throws IOException, InterruptedException {
    final ObjectNode body = mapper.createObjectNode().put("limit", 1).put("with_payload", false);
    body.putObject("filter").putArray("must").add(match(DAILY_NO, "value", place));
    final JsonNode points = post("/points/scroll", body).path("points");
    return points.isEmpty()
        ? OptionalInt.empty()
        : OptionalInt.of(points.get(0).path("id").asInt());
  }

  private static Verse verse(final JsonNode point) {
    final JsonNode payload = point.path("payload");
    return new Verse(payload.path("text").asText(), payload.path("modern").asText());
  }

  /** The points nearest a question in one wording, of those a condition lets through. */
  private ObjectNode search(
      final float[] question, final Wording wording, final int limit, final ObjectNode must) {
    final ObjectNode search = nearest(question, wording, limit);
    search.putObject("filter").putArray("must").add(must);
    return search;
  }

  private ObjectNode nearest(final float[] question, final Wording wording, final int limit) {
    final ObjectNode search = mapper.createObjectNode().put("using", wording.vector);
    final ArrayNode vector = search.put("limit", limit).putArray("query");
    for (final float x : question) vector.add(x);
    return search;
  }

  /** A filter condition: the payload key matches this value, has these words or this phrase. */
  private ObjectNode match(final String key, final String how, final Object wanted) {
    final ObjectNode condition = mapper.createObjectNode().put("key", key);
    condition.putObject("match").set(how, mapper.valueToTree(wanted));
    return condition;
  }

  private JsonNode post(final String path, final ObjectNode body)
      throws IOException, InterruptedException {
    final HttpRequest.Builder request =
        HttpRequest.newBuilder(
                URI.create(props.qdrantUrl() + "/collections/" + props.collection() + path))
            .timeout(Duration.ofSeconds(props.timeoutSeconds()))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));
    if (!props.qdrantApiKey().isBlank()) request.header("api-key", props.qdrantApiKey());
    final HttpResponse<String> res =
        http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() != 200) {
      throw new IOException("Qdrant error: HTTP " + res.statusCode());
    }
    return mapper.readTree(res.body()).path("result");
  }
}
