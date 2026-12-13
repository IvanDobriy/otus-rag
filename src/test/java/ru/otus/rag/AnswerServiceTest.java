package ru.otus.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.model.chat.ChatModel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class AnswerServiceTest {
    @TempDir
    Path temporary;

    @Test
    void logsMissingContextWithoutCallingModel() throws Exception {
        var mapper = new ObjectMapper();
        var model = mock(ChatModel.class);
        var path = temporary.resolve("queries.jsonl");
        var settings = new RagApplication.Settings(temporary, temporary.resolve("index"), path,
                Search.Ranking.BM25, true, 10, 1100, "http://localhost:11434", "qwen3:4b-instruct");
        var service = new AnswerService(new Search(List.of(), settings.ranking(), settings.stemming()),
                model, new ModelUsageListener(), new QueryLog(mapper, path), settings);
        assertEquals(AnswerService.NO_ANSWER, service.answer("Вопрос\nиз письма", false));
        verifyNoInteractions(model);
        var lines = Files.readAllLines(path);
        assertEquals(1, lines.size());
        var record = mapper.readTree(lines.getFirst());
        assertEquals("Вопрос\nиз письма", record.get("question").asText());
        assertTrue(record.get("found").isEmpty());
        assertTrue(record.get("retrieved_chunks").isEmpty());
    }

    @Test
    void retrievalScansMiddleOfLongQuestion() {
        var search = new Search(List.of(new DocumentIndex.Chunk("guide.md", "Сейф хранится в архиве.")),
                Search.Ranking.BM25, true);
        String filler = "Обсуждалась очередная повестка. ".repeat(6000);
        var result = search.find(filler + " Где хранится сейф? " + filler, 5, false);
        assertEquals("guide.md", result.hits().getFirst().file());
        assertTrue(result.questionParts().stream().anyMatch(part -> part.contains("Где хранится сейф?")));
    }
}
