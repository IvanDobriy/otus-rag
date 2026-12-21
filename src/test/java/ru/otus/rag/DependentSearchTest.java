package ru.otus.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DependentSearchTest {
    @Test
    void searchesWithAnAnchorFromTheCitedPassage() {
        var planner = mock(ChatModel.class);
        when(planner.chat(any(ChatMessage.class), any(ChatMessage.class))).thenReturn(
                ChatResponse.builder().aiMessage(AiMessage.from("""
                        {"anchor":"Зенит","source":1,"quote":"Пёс живёт в доме Зенит.","query":"Зенит адрес"}
                        """)).build(),
                ChatResponse.builder().aiMessage(AiMessage.from("{}")).build());
        var evidence = new Search.Hit("a.md", "Пёс живёт в доме Зенит.", 3);
        var address = new Search.Hit("b.md", "Зенит находится на Садовой улице.", 4);
        var first = new Search.Result(List.of("дом пёс"), List.of("Какой адрес у дома, который приютил пса?"),
                List.of(evidence));
        var search = mock(Search.class);
        when(search.find("Зенит адрес", 6, "Зенит"))
                .thenReturn(new Search.Result(List.of("зенит адрес"), List.of(), List.of(address)));

        var result = DependentSearch.expand(search, first, 6, planner, new ObjectMapper(), new java.util.ArrayList<>());
        assertEquals(List.of(evidence, address), result.hits());
        assertEquals(List.of("дом пёс", "зенит адрес"), result.queries());
    }
}
