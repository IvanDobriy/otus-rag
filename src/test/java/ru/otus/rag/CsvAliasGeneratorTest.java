package ru.otus.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CsvAliasGeneratorTest {
    @Test
    void addsAliasesOnlyToSearchCopyAndReusesThemOnRestart(@TempDir Path temp) throws Exception {
        var mapper = new ObjectMapper();
        var model = mock(ChatModel.class);
        when(model.chat(any(SystemMessage.class), any(UserMessage.class))).thenReturn(ChatResponse.builder()
                .aiMessage(AiMessage.from("""
                        {"год":["год"],"ночи":["полевые наблюдения","данные 2026","полевые наблюдения"],"иная":["чужое поле"]}
                        """)).build());
        var generator = new CsvAliasGenerator(mapper, model);
        Path docs = Files.createDirectory(temp.resolve("docs"));
        Path cache = temp.resolve("index.json");
        var csv = "год,ночи\n2016,205\n2017,215\n";
        var file = docs.resolve("table.csv");
        Files.writeString(file, csv);
        var original = DocumentIndex.load(mapper, docs, cache, 200);
        var enriched = DocumentIndex.load(mapper, docs, cache, 200, generator, "aliases-v1");
        assertEquals(enriched, DocumentIndex.load(mapper, docs, cache, 200, generator, "aliases-v1"));
        verify(model, times(1)).chat(any(SystemMessage.class), any(UserMessage.class));

        var copy = enriched.getFirst().cached().copy();
        assertEquals(original.getFirst().cached().copy().sourceText(), copy.sourceText());
        assertTrue(copy.searchText().endsWith("\nполевые наблюдения"));
        assertFalse(copy.searchText().contains("2026"));
        assertEquals(1, copy.searchText().split("полевые наблюдения", -1).length - 1);
        assertEquals(csv, Files.readString(file));
        assertEquals(original, DocumentIndex.load(mapper, docs, cache, 200));
    }
}
