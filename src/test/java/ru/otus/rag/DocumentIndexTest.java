package ru.otus.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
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
                1100, (name, text) -> List.of(new DocumentIndex.CachedChunk(text)));
        @SuppressWarnings("unchecked")
        BiFunction<String, String, List<DocumentIndex.CachedChunk>> indexing = mock(BiFunction.class);
        when(indexing.apply("changed.md", "новый")).thenReturn(List.of(new DocumentIndex.CachedChunk("новый")));
        var second = DocumentIndex.refresh(first,
                Map.of("same.md", bytes("один"), "changed.md", bytes("новый")), 1100, indexing);
        assertSame(first.files().get("same.md"), second.files().get("same.md"));
        assertTrue(!second.files().containsKey("deleted.md"));
        assertEquals("новый", second.files().get("changed.md").chunks().getFirst().text());
        org.mockito.Mockito.verify(indexing).apply("changed.md", "новый");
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

    @Test
    void enrichesCompleteCsvRowsWhileKeepingTheOriginalSource(@TempDir Path temp) throws Exception {
        var mapper = new ObjectMapper();
        var docs = Files.createDirectory(temp.resolve("docs"));
        var cache = temp.resolve("cache/chunks.json");
        var file = docs.resolve("table.csv");
        String header = "год,отработано_ночей,примечание";
        String targetRow = "2016,205,\"строка с запятой,\nи переносом\"";
        String data = "# Журнал\n" + header + "\n"
                + "2015,23,обычные наблюдения\n".repeat(12) + targetRow + "\n";
        Files.writeString(file, data);
        var chunks = DocumentIndex.load(mapper, docs, cache, 200);
        var row = chunks.stream().filter(chunk -> chunk.cached().copy() != null
                && chunk.cached().copy().searchText().contains("отработано ночей: 205")).findFirst().orElseThrow();
        assertTrue(row.cached().copy().sourceText().contains(header));
        assertTrue(row.cached().copy().sourceText().contains(targetRow));
        assertTrue(row.cached().copy().searchText().contains("примечание: строка с запятой,\nи переносом"));
        assertEquals(data, Files.readString(file));
        assertEquals(chunks, DocumentIndex.load(mapper, docs, cache, 200));

        var search = new Search(chunks, Search.Ranking.BM25, true, 2, null, true);
        var match = search.find("Сколько ночей отработано в 2016 году?", 1, false).hits().getFirst();
        assertEquals("table.csv", match.file());
        assertTrue(match.text().contains("2016,205"));
        assertTrue(match.text().contains(header));
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
