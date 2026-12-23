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
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.stereotype.Service;

/**
 * Turns a question into the vector it is searched by: the cluster's embedding service (the
 * reranker's {@code /embed}, Qwen3-Embedding-0.6B), the model the collection's vectors came from.
 */
@Service
public class Embedder {

  private final BibleProperties props;
  private final ObjectMapper mapper = new ObjectMapper();
  private final HttpClient http;

  public Embedder(final BibleProperties props) {
    this.props = props;
    this.http =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
  }

  /**
   * A question's vector.
   *
   * @throws IOException if the service refused, failed, took too long or sent no vector
   * @throws InterruptedException if interrupted while waiting
   */
  public float[] embed(final String question) throws IOException, InterruptedException {
    final ObjectNode body = mapper.createObjectNode().put("normalize", true).put("truncate", true);
    body.putArray("inputs").add(props.embedInstruction() + question);
    final HttpRequest.Builder builder =
        HttpRequest.newBuilder(URI.create(props.embedUrl()))
            .timeout(Duration.ofSeconds(props.timeoutSeconds()))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));
    if (!props.embedKey().isBlank()) {
      builder.header("Authorization", "Bearer " + props.embedKey());
    }
    final HttpRequest request = builder.build();
    final HttpResponse<String> res = http.send(request, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() != 200) {
      throw new IOException("Embedding error: HTTP " + res.statusCode());
    }
    final JsonNode numbers = mapper.readTree(res.body()).path(0);
    if (numbers.isEmpty()) throw new IOException("Embedding error: no vector");
    final float[] vector = new float[numbers.size()];
    for (int i = 0; i < vector.length; i++) vector[i] = (float) numbers.get(i).asDouble();
    return vector;
  }
}
