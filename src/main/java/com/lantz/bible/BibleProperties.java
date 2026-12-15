package com.lantz.bible;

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
 * @param embedInstruction what is put before a question so the model reads it as a search
 * @param namedShown how many verses of a story known by name are shown before "goes on to"
 * @param topicShown the same for one of a topic's passages
 * @param topicPassages how many of a topic's passages are shown
 */
@ConfigurationProperties(prefix = "bible")
public record BibleProperties(
    @DefaultValue("http://localhost:6333") String qdrantUrl,
    @DefaultValue("") String qdrantApiKey,
    @DefaultValue("bible") String collection,
    @DefaultValue("15") long timeoutSeconds,
    @DefaultValue("http://localhost:8090/embed") String embedUrl,
    @DefaultValue("") String embedInstruction,
    @DefaultValue("30") int namedShown,
    @DefaultValue("12") int topicShown,
    @DefaultValue("5") int topicPassages) {}
