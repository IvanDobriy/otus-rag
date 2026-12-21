package ru.otus.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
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
import static org.junit.jupiter.api.Assertions.assertTrue;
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

    private static final String SELECT = "{\"sufficient\":true,\"sources\":[1,2]}";
    private static final String ANSWER = "Архив в подвале [1, 2].";
    private static final String QUESTION = "Где архив?";

    private final ObjectMapper mapper = new ObjectMapper();
    private final ChatModel model = mock(ChatModel.class);
    private final ChatModel planner = mock(ChatModel.class);

    @TempDir
    Path directory;

    private ChatResponse reply(String text) {
        return ChatResponse.builder().aiMessage(AiMessage.from(text)).finishReason(FinishReason.STOP).build();
    }

    private com.fasterxml.jackson.databind.JsonNode ask(String question, int status) throws Exception {
        var search = mock(Search.class);
        var result = new Search.Result(List.of("архив"), List.of(question),
                List.of(new Search.Hit("a.md", "Архив в подвале.", 1),
                        new Search.Hit("b.md", "В подвале хранится архив.", 0.8)));
        when(search.find(question, 6)).thenReturn(result);
        when(search.finish(result, 6)).thenReturn(result);
        var path = directory.resolve("queries.jsonl");
        var service = new AnswerService(search, model, new ModelUsageListener(), new QueryLog(mapper, path),
                new FollowUpSearch(planner, planner), mapper);
        var http = new AskController(service).ask(question).call();
        assertEquals(status, http.getStatusCode().value());
        var entry = mapper.readTree(Files.readString(path));
        if (status == 200) {
            assertEquals(http.getBody(), entry.get("answer").asText());
        }
        return entry;
    }

    @ParameterizedTest
    @CsvSource({"'   ',STOP,model_empty", "partial,LENGTH,model_truncated"})
    void onlyFinalFailureReturnsBadGateway(String content, FinishReason reason, String code) throws Exception {
        var failed = ChatResponse.builder().aiMessage(AiMessage.from(content)).finishReason(reason).build();
        when(model.chat(any(ChatRequest.class))).thenReturn(reply(SELECT), failed);
        var entry = ask(QUESTION, 502);
        assertEquals(code, entry.path("refusal_reason").asText());
        assertEquals("Не удалось получить ответ от модели", entry.path("answer").asText());
    }

    @Test
    void rejectsMalformedFinalStructuredAnswer() throws Exception {
        when(planner.chat(any(ChatMessage.class), any(ChatMessage.class))).thenReturn(reply("нет данных"));
        when(model.chat(any(ChatRequest.class))).thenReturn(reply(SELECT), reply("{bad"));
        var entry = ask("Сколько лет было сотруднику в день открытия?", 502);
        assertEquals("model_invalid_json", entry.path("refusal_reason").asText());
    }

    @ParameterizedTest
    @CsvSource({"planning,'Какой адрес у дома, который хранит архив?'",
            "surname,Сколько лет было сотруднику в день открытия?"})
    void truncatedPlannerKeepsEvidence(String stage, String question) throws Exception {
        when(planner.chat(any(ChatMessage.class), any(ChatMessage.class))).thenReturn(
                ChatResponse.builder().aiMessage(AiMessage.from("{")).finishReason(FinishReason.LENGTH).build());
        when(model.chat(any(ChatRequest.class))).thenReturn(reply(SELECT), reply(ANSWER), reply("{\"supported\":true}"));
        var entry = ask(question, 200);
        assertEquals(stage, entry.at("/step_errors/0/step").asText());
        assertEquals("model_truncated", entry.at("/step_errors/0/reason").asText());
        assertEquals("Архив в подвале.\n\nИсточники\n- a.md\n- b.md", entry.get("answer").asText());
        assertTrue(entry.get("answer_supported").asBoolean());
    }

    @Test
    void invalidOptionalJsonDoesNotDiscardFinalAnswer() throws Exception {
        when(model.chat(any(ChatRequest.class))).thenReturn(reply("{} trailing"), reply(ANSWER), reply("bad"));
        var entry = ask(QUESTION, 200);
        assertEquals("sufficiency", entry.at("/step_errors/0/step").asText());
        assertEquals("verification", entry.at("/step_errors/1/step").asText());
        assertEquals(2, entry.get("sources").size());
    }

    @Test
    void rejectsUnsupportedClaimEvenAfterPositiveSelection() throws Exception {
        when(model.chat(any(ChatRequest.class))).thenReturn(reply(SELECT), reply("Архив на крыше [1]."),
                reply("{\"supported\":false}"));
        var entry = ask(QUESTION, 200);
        assertEquals(AnswerService.NO_ANSWER, entry.get("answer").asText());
        assertEquals("unsupported_answer", entry.get("refusal_reason").asText());
        assertTrue(entry.get("sources").isEmpty());
    }
}
