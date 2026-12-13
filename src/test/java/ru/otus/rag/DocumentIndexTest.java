package ru.otus.rag;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DocumentIndexTest {
    @Test
    void reusesUnchangedFilesAndReindexesChanges() {
        var first = DocumentIndex.refresh(null,
                Map.of("same.md", bytes("один"), "changed.md", bytes("старый"), "deleted.md", bytes("три")),
                1100, UnaryOperator.identity());
        @SuppressWarnings("unchecked")
        UnaryOperator<String> indexing = mock(UnaryOperator.class);
        when(indexing.apply("новый")).thenReturn("новый");
        var second = DocumentIndex.refresh(first,
                Map.of("same.md", bytes("один"), "changed.md", bytes("новый")), 1100, indexing);
        assertSame(first.files().get("same.md"), second.files().get("same.md"));
        assertTrue(!second.files().containsKey("deleted.md"));
        assertEquals("новый", second.files().get("changed.md").chunks().getFirst());
        org.mockito.Mockito.verify(indexing).apply("новый");
        org.mockito.Mockito.verifyNoMoreInteractions(indexing);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
