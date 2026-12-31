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

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The app's settings ({@code bible.*}).
 *
 * @param qdrantUrl Qdrant's REST address
 * @param qdrantApiKey its API key; blank sends none
 * @param collection the collection load/load_bible.py fills
 * @param timeoutSeconds how long one request to Qdrant or the embedder may take
 * @param embedUrl the embedding service's {@code /embed} (the reranker, Qwen3-Embedding-0.6B)
 * @param embedKey the key {@code /embed} wants from a caller on another machine (the reranker's
 *     {@code --api-key-file}); blank sends none, as for a reranker on this machine
 * @param embedInstruction what is put before a question so the model reads it as a search
 * @param namedShown how many verses of a story known by name are shown before "goes on to"
 * @param topicShown the same for one of a topic's passages
 * @param topicPassages how many of a topic's passages are shown
 * @param cacheSize how many recent questions' answers are kept; 0 keeps none
 * @param cacheMinutes how long an answer is kept
 * @param searchesPerMinute how many searches one address may make in a minute
 */
@ConfigurationProperties(prefix = "bible")
public record BibleProperties(
    @DefaultValue("http://localhost:6333") String qdrantUrl,
    @DefaultValue("") String qdrantApiKey,
    @DefaultValue("bible") String collection,
    @DefaultValue("15") long timeoutSeconds,
    @DefaultValue("http://localhost:8090/embed") String embedUrl,
    @DefaultValue("") String embedKey,
    @DefaultValue("") String embedInstruction,
    @DefaultValue("30") int namedShown,
    @DefaultValue("12") int topicShown,
    @DefaultValue("5") int topicPassages,
    @DefaultValue("500") int cacheSize,
    @DefaultValue("60") int cacheMinutes,
    @DefaultValue("30") int searchesPerMinute) {}
