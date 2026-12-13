package ru.otus.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
                1100, text -> List.of(new DocumentIndex.CachedChunk(text)));
        @SuppressWarnings("unchecked")
        Function<String, List<DocumentIndex.CachedChunk>> indexing = mock(Function.class);
        when(indexing.apply("новый")).thenReturn(List.of(new DocumentIndex.CachedChunk("новый")));
        var second = DocumentIndex.refresh(first,
                Map.of("same.md", bytes("один"), "changed.md", bytes("новый")), 1100, indexing);
        assertSame(first.files().get("same.md"), second.files().get("same.md"));
        assertTrue(!second.files().containsKey("deleted.md"));
        assertEquals("новый", second.files().get("changed.md").chunks().getFirst().text());
        org.mockito.Mockito.verify(indexing).apply("новый");
        org.mockito.Mockito.verifyNoMoreInteractions(indexing);
    }

    @Test
    void reopensSnapshotAndReflectsFileEditsAndDeletions(@TempDir Path temp) throws Exception {
        var mapper = new ObjectMapper();
        var docs = Files.createDirectory(temp.resolve("docs"));
        var cache = temp.resolve("cache/chunks.json");
        var file = docs.resolve("file.md");
        Files.writeString(file, "Первое значение.");
        var cold = DocumentIndex.load(mapper, docs, cache, 1100);
        assertEquals(cold, DocumentIndex.load(mapper, docs, cache, 1100));
        Files.writeString(file, "Второе значение.");
        assertEquals("Второе значение.", DocumentIndex.load(mapper, docs, cache, 1100).getFirst().text());
        Files.delete(file);
        assertTrue(DocumentIndex.load(mapper, docs, cache, 1100).isEmpty());
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
