package ru.otus.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.FinishReason;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ModelOutputTest {
    @Test
    void nullContentFromOllamaIsAModelFailure() {
        var message = mock(AiMessage.class);
        var response = ChatResponse.builder().aiMessage(message).finishReason(FinishReason.STOP).build();
        var error = assertThrows(ModelOutput.Failure.class, () -> ModelOutput.text(() -> response));
        assertEquals("model_empty", error.getMessage());
    }

    @ParameterizedTest
    @CsvSource({"'   ',STOP,model_empty", "partial,LENGTH,model_truncated",
            "bad,STOP,model_invalid_json", "{} trailing,STOP,model_invalid_json", "{},STOP,model_invalid_json"})
    void logsFailureAndReturnsBadGateway(String content, FinishReason reason, String code,
                                        @TempDir Path directory) throws Exception {
        var mapper = new ObjectMapper();
        var model = mock(ChatModel.class);
        var response = ChatResponse.builder().aiMessage(AiMessage.from(content)).finishReason(reason).build();
        when(model.chat(any(ChatRequest.class))).thenReturn(response);
        var search = mock(Search.class);
        var result = new Search.Result(List.of("архив"), List.of("Где архив?"),
                List.of(new Search.Hit("a.md", "Архив в подвале.", 1)));
        when(search.find("Где архив?", 6)).thenReturn(result);
        when(search.finish(result, 6)).thenReturn(result);
        var follow = mock(FollowUpSearch.class);
        when(follow.kind(result)).thenReturn(FollowUpSearch.Kind.NONE);
        when(follow.expandDependent(search, result, 6, mapper)).thenReturn(result);
        var path = directory.resolve("queries.jsonl");
        var service = new AnswerService(search, model, new ModelUsageListener(), new QueryLog(mapper, path),
                follow, mapper);
        var http = new AskController(service).ask("Где архив?").call();
        assertEquals(502, http.getStatusCode().value());
        var entry = mapper.readTree(Files.readString(path));
        assertEquals(code, entry.path("refusal_reason").asText());
        assertEquals("Не удалось получить ответ от модели", entry.path("answer").asText());
    }
}
