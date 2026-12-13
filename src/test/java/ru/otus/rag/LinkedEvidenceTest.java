package ru.otus.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LinkedEvidenceTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void calculatesCompletedYearsFromCitedDates() {
        var evidence = List.of(
                new QueryLog.Retrieved("bio.md", "Родилась 8 декабря 1902 г.", 1, 1),
                new QueryLog.Retrieved("event.md", "Первый свет: 17 октября 1978 г.", 1, 2));
        String json = """
                {"birth":"1902-12-08","event":"1978-10-17","birth_source":1,"event_source":2}
                """;
        assertTrue(LinkedEvidence.answer(mapper, FollowUpSearch.Kind.AGE_AT_EVENT, json, evidence).contains("75 лет"));
        assertEquals(AnswerService.NO_ANSWER,
                LinkedEvidence.answer(mapper, FollowUpSearch.Kind.AGE_AT_EVENT, json.replace("1902", "1903"), evidence));
    }

    @Test
    void acceptsOnlyAnInOfficeDirectorWithAllFactsOnTheSameRow() {
        var evidence = List.of(
                new QueryLog.Retrieved("directors.md",
                        "| Директор | Годы жизни | Срок директорства |\n"
                        + "| Борис Эллипсов | р. 1947 | 1998 – 2015 |\n| Другой директор | 1955 | 1985–1998 |", 1, 1),
                new QueryLog.Retrieved("event.md", "Запуск произошёл в 2011 году.", 1, 2));
        String json = """
                {"event_year":2011,"event_source":2}
                """;
        String answer = LinkedEvidence.answer(mapper, FollowUpSearch.Kind.ROLE_AT_EVENT, json, evidence);
        assertTrue(answer.contains("Борис Эллипсов") && answer.contains("1947"));
        assertEquals(AnswerService.NO_ANSWER,
                LinkedEvidence.answer(mapper, FollowUpSearch.Kind.ROLE_AT_EVENT, json.replace("2011", "1998"), evidence));
    }
}
