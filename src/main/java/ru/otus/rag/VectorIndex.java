package ru.otus.rag;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import java.util.ArrayList;
import java.util.List;

final class VectorIndex {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(VectorIndex.class);
    private static final int BATCH_SIZE = 16;
    private static final String FILE = "file";

    private final EmbeddingModel model;
    private final double minScore;
    private final InMemoryEmbeddingStore<TextSegment> store = new InMemoryEmbeddingStore<>();

    VectorIndex(List<DocumentIndex.Chunk> chunks, EmbeddingModel model, double minScore, EmbeddingCache cache) {
        this.model = model;
        this.minScore = minScore;
        for (int start = 0; start < chunks.size(); start += BATCH_SIZE) {
            var segments = chunks.subList(start, Math.min(start + BATCH_SIZE, chunks.size())).stream()
                    .map(chunk -> TextSegment.from(chunk.text(), Metadata.from(FILE, chunk.file())))
                    .toList();
            var embeddings = cache.embed(segments, model);
            store.addAll(embeddings, segments);
            int done = start + segments.size();
            LOG.info("Эмбеддинги: обработано {}/{} фрагментов ({}%), новых векторов {}, из кеша {}",
                    done, chunks.size(), done * 100L / chunks.size(), cache.generatedCount(), cache.cachedCount());
        }
    }

    List<List<Search.Hit>> find(List<String> queries, int limit) {
        if (store.size() == 0) {
            return queries.stream().map(query -> List.<Search.Hit>of()).toList();
        }
        List<List<Search.Hit>> results = new ArrayList<>();
        for (int start = 0; start < queries.size(); start += BATCH_SIZE) {
            var segments = queries.subList(start, Math.min(start + BATCH_SIZE, queries.size())).stream()
                    .map(TextSegment::from).toList();
            for (var embedding : model.embedAll(segments).content()) {
                var request = EmbeddingSearchRequest.builder()
                        .queryEmbedding(embedding).maxResults(limit).minScore(minScore).build();
                results.add(store.search(request).matches().stream()
                        .map(match -> new Search.Hit(match.embedded().metadata().getString(FILE),
                                match.embedded().text(), match.score()))
                        .toList());
            }
        }
        return results;
    }
}
