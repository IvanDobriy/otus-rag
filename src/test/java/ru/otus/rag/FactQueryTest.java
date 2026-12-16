package ru.otus.rag;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FactQueryTest {
    @Test
    void joinsTheMatchingQuoteWithItsOwnTitle() {
        var result = result("Какова площадь парка, где растёт красный клён?");
        assertEquals("Какова площадь парка «Север»?\nЗдесь растёт красный клён.",
                FactQuery.refine(result, Map.of("a", "Парк «Север»", "b", "Парк «Юг»")));
    }

    @Test
    void skipsUnsupportedExpansion() {
        assertEquals("", FactQuery.refine(result("Какова площадь парка, где стоит дворец?"), Map.of()));
    }

    private static Search.Result result(String question) {
        var node = new SearchGraph.Node(1, null, question, SearchGraph.Type.LINKED, false, 2, 0, 2);
        return new Search.Result(List.of(), List.of(question), List.of(
                new Search.Hit("b", "Красный цвет забора.", 2),
                new Search.Hit("a", "Здесь растёт красный клён. Вход свободный.", 1)), List.of(node));
    }
}
