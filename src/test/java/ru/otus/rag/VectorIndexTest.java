package ru.otus.rag;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class VectorIndexTest {
    @Test
    void retrievesByVectorSimilarityAndPreservesSource() {
        var model = mock(EmbeddingModel.class);
        when(model.embedAll(anyList())).thenAnswer(call -> {
            List<TextSegment> segments = call.getArgument(0);
            var vectors = segments.stream().map(segment -> segment.text().equals("Снег")
                    ? Embedding.from(new float[]{1, 0})
                    : Embedding.from(new float[]{0, 1})).toList();
            return Response.from(vectors);
        });
        var chunks = List.of(new DocumentIndex.Chunk("weather.md", "Снег"),
                new DocumentIndex.Chunk("archive.md", "Сейф хранится в архиве."));
        var cache = mock(EmbeddingCache.class);
        when(cache.embed(anyList(), org.mockito.ArgumentMatchers.eq(model)))
                .thenAnswer(call -> model.embedAll(call.getArgument(0)).content());
        var index = new VectorIndex(chunks, model, 0.55, cache);
        var search = new Search(chunks, index);

        var result = search.finish(search.find("Где находится хранилище?", 6), 6);

        assertEquals(1, result.hits().size());
        assertEquals("archive.md", result.hits().getFirst().file());
        assertEquals("Сейф хранится в архиве.", result.hits().getFirst().text());
    }
}
