package ru.otus.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvidenceCheckTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final List<QueryLog.Retrieved> hits = List.of(
            new QueryLog.Retrieved("a", "Первый", 1, 1),
            new QueryLog.Retrieved("b", "Второй", 0.9, 2));

    @Test
    void keepsOnlyVerifiedSourcesWithNewCitationNumbers() {
        var result = EvidenceCheck.parse(mapper, "{\"sufficient\":true,\"sources\":[2,2]}", hits);
        assertEquals(List.of(new QueryLog.Retrieved("b", "Второй", 0.9, 1)), result);
    }

    @Test
    void protectsEachStepButDoesNotRestoreUnrelatedPassages() {
        var root = List.of(new Search.Hit("a", "Первый", 20));
        var child = List.of(new Search.Hit("b", "Второй", 10));
        var steps = List.of(root, child);
        var selected = List.of(new QueryLog.Retrieved("b", "Второй", 0.9, 1));
        var candidates = List.of(hits.getFirst(), hits.getLast(), new QueryLog.Retrieved("a", "Другой", 0.5, 3));
        assertEquals(hits, EvidenceCheck.resolve(steps, candidates, selected));
        assertEquals(candidates, EvidenceCheck.resolve(steps, candidates, List.of()));
        assertEquals(selected, EvidenceCheck.resolve(List.of(root), candidates, selected));
        assertTrue(EvidenceCheck.resolve(List.of(root), candidates, List.of()).isEmpty());
    }

    @Test
    void rejectsUnsupportedOrInvalidDecisions() {
        for (String json : List.of("bad", "{}", "{\"sufficient\":false,\"sources\":[1]}",
                "{\"sufficient\":true,\"sources\":[1,3]}", "{\"sufficient\":true,\"sources\":[]}")) {
            assertTrue(EvidenceCheck.parse(mapper, json, hits).isEmpty());
        }
    }
}
