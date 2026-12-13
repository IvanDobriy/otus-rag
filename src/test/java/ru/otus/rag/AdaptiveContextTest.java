package ru.otus.rag;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AdaptiveContextTest {
    private static final String QUESTION = "Кто руководил проектом Северный Луч?";
    private static final List<Search.Hit> HITS = List.of(
            new Search.Hit("a.md", "Проектом Северный Луч руководил Квадратов.", 8),
            new Search.Hit("b.md", "Описание проекта.", 6),
            new Search.Hit("c.md", "Северный Луч", 5),
            new Search.Hit("d.md", "Прочее", 4));

    @Test
    void shortensOnlyAConfidentSimpleQuestion() {
        var result = new Search.Result(List.of(), List.of(QUESTION), HITS);
        assertEquals(HITS.subList(0, 3), AdaptiveContext.select(QUESTION, result, true));
        assertEquals(HITS, AdaptiveContext.select(QUESTION + " и сколько человек участвовало?", result, true));
        assertEquals(HITS, AdaptiveContext.select(QUESTION + " Архив. ".repeat(30), result, true));

        var weak = List.of(new Search.Hit("a.md", "Посторонние сведения", 8),
                new Search.Hit("b.md", "Посторонние сведения", 7),
                new Search.Hit("c.md", "Посторонние сведения", 6), HITS.getLast());
        var weakResult = new Search.Result(List.of(), List.of(QUESTION), weak);
        assertEquals(weak, AdaptiveContext.select(QUESTION, weakResult, true));
    }
}
