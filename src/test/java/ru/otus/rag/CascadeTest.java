package ru.otus.rag;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CascadeTest {
    private final VectorIndex vectors = mock(VectorIndex.class);
    private final String question = "глубина озера";
    private final Search search = new Search(List.of(new DocumentIndex.Chunk("lake", question)),
            Search.Ranking.CASCADE, false, 2, vectors, false);

    @Test
    void skipsVectorsForStrongLexicalLeader() {
        var root = search.find(question, 6, false);
        var strong = new Search.Result(root.queries(), root.questionParts(),
                List.of(new Search.Hit("lake", question, 8)), root.graph());
        assertTrue(Cascade.confident(search.finish(strong, 6), false));
        verifyNoInteractions(vectors);
    }

    @Test
    void requiresAgreementAfterFusionAndChecksMultiStepQuestions() {
        var root = search.find(question, 6, false);
        assertFalse(Cascade.confident(root, false));
        when(vectors.find(List.of(question), 6)).thenReturn(List.of(root.hits()));
        var fused = search.finish(root, 6);
        assertTrue(Cascade.confident(fused, false));
        assertFalse(Cascade.confident(fused.append(root, fused.hits()), false));
        when(vectors.find(List.of(question), 6)).thenReturn(List.of(List.of()));
        assertFalse(Cascade.confident(search.finish(root, 6), false));
    }
}
