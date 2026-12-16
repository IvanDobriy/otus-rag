package ru.otus.rag;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SearchGraphTest {
    private final VectorIndex vectors = mock(VectorIndex.class);
    private final DocumentIndex.SearchCopy copy = new DocumentIndex.SearchCopy("год,цена\n2020,10", "год 2020 цена 10");
    private final Search search = new Search(List.of(
            new DocumentIndex.Chunk("data.csv", new DocumentIndex.CachedChunk("2020,10", copy)),
            new DocumentIndex.Chunk("other.md", "Цена товара за год.")),
            Search.Ranking.HYBRID, true, 2, vectors, true);

    @Test
    void matchesCsvAndKeepsDistinctChunksInSameFile() {
        String query = "Актуальная цена товара?";
        when(vectors.find(List.of(query), 6)).thenReturn(List.of(List.of(
                new Search.Hit("data.csv", "2020,10", 0.9),
                new Search.Hit("other.md", "Иной фрагмент", 0.8))));
        var result = search.find(query, 6, false);
        assertEquals(List.of(copy.sourceText(), "Цена товара за год.", "Иной фрагмент"), result.hits().stream().map(Search.Hit::text).toList());
        assertEquals(new SearchGraph.Node(1, null, query, SearchGraph.Type.CURRENT, true, 2, 2, 3),
                result.graph().getFirst());
    }

    @Test
    void usesBothSearchesOnEveryNode() {
        var root = search.find("Цена в 2020 году?", 6, false);
        assertEquals(SearchGraph.Type.EXACT, root.graph().getFirst().type());
        verify(vectors).find(List.of("Цена в 2020 году?"), 6);
        String query = "цена товара";
        when(vectors.find(List.of(query), 6)).thenReturn(List.of(List.of()));
        var child = search.find(query, 6, false);
        assertEquals(2, child.hits().size());
        verify(vectors).find(List.of(query), 6);
        var graph = root.append(child, root.hits()).graph();
        assertEquals(1, graph.getLast().parent());
        assertTrue(graph.getLast().embedding());
        assertEquals(SearchGraph.Type.DESCRIPTIVE, graph.getLast().type());
    }

    @Test
    void keepsVectorOnlyMatchesAndRespectsRequiredTerms() {
        String query = "Стоимость";
        when(vectors.find(List.of(query), 6)).thenReturn(List.of(List.of(
                new Search.Hit("other.md", "Цена товара за год.", 0.9),
                new Search.Hit("data.csv", "2020,10", 0.8))));
        assertEquals(2, search.find(query, 6, false).hits().size());
        var anchored = search.find(query, 6, false, "2020");
        assertEquals(List.of("data.csv"), anchored.hits().stream().map(Search.Hit::file).toList());
    }

    @Test
    void fusionPromotesSharedPassagesAndIncludesUniqueHitsFromBothLists() {
        var routed = new Search(List.of(new DocumentIndex.Chunk("data.csv",
                new DocumentIndex.CachedChunk("2020,10", copy)),
                new DocumentIndex.Chunk("other.md", "Цена товара за год."),
                new DocumentIndex.Chunk("extra.md", "Тариф")),
                Search.Ranking.HYBRID, true, 2, vectors, true);
        String query = "Актуальная цена товара?";
        when(vectors.find(List.of(query), 3)).thenReturn(List.of(List.of(
                new Search.Hit("extra.md", "Тариф", 0.9),
                new Search.Hit("data.csv", "2020,10", 0.8))));
        var result = routed.find(query, 3, false);
        assertEquals(List.of("data.csv", "extra.md", "other.md"),
                result.hits().stream().map(Search.Hit::file).toList());
        assertEquals(copy.sourceText(), result.hits().getFirst().text());
    }

    @Test
    void defersVectorSearchUntilTheGraphIsComplete() {
        var late = new Search(List.of(new DocumentIndex.Chunk("a", "город Альфа")),
                Search.Ranking.LATE_FUSION, true, 2, vectors, true);
        var root = late.find("город", 2, false);
        var step = late.find("Альфа", 2, false);
        var graph = root.append(step, step.hits());
        verifyNoInteractions(vectors);
        var batch = List.of("город", "Альфа", "город\nгород Альфа");
        var extra = new Search.Hit("b", "Бета", 0.9);
        when(vectors.find(batch, 2)).thenReturn(List.of(List.of(extra, new Search.Hit("c", "Гамма", 0.85)),
                List.of(new Search.Hit("a", "город Альфа", 0.8)), List.of()));
        var result = late.finish(graph, 2);
        verify(vectors).find(batch, 2);
        assertEquals(List.of("a", "b"), result.hits().stream().map(Search.Hit::file).toList());
        assertEquals(List.of(false, false, true), result.graph().stream().map(SearchGraph.Node::embedding).toList());
        assertEquals(1.0 / 62 + 1.0 / 61, result.hits().getFirst().score(), 1e-10);
        assertEquals(2, result.graph().getLast().parent());
        assertEquals(root.questionParts(), result.questionParts());
        assertEquals(List.of(root.hits(), step.hits()), result.stepHits());
    }
}
