package ru.otus.rag;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CitationRepairTest {
    private static final String QUESTION = "Сколько заявок принято в 2020 году?";
    private static final String CLAIM = "В 2020 году принято 17 заявок.";
    private static final String TABLE = "год,принято,отклонено\n2020,17,5\n2021,5,17";
    private final QueryLog.Retrieved table = new QueryLog.Retrieved("a.csv", TABLE, 1, 1);
    private final QueryLog.Retrieved note = new QueryLog.Retrieved("b.md", CLAIM, 1, 2);

    @Test
    void matchesOneSourceOnly() {
        assertEquals(Optional.of("a.csv"), CitationRepair.source(QUESTION, CLAIM, List.of(table)));
        assertEquals(Optional.of("b.md"), CitationRepair.source(QUESTION, CLAIM, List.of(note)));
        assertTrue(CitationRepair.source(QUESTION, CLAIM, List.of(table, note)).isEmpty());
    }

    @Test
    void requiresAnUnambiguousRowOrTotal() {
        var months = "год,период,принято\n2020,май,17\n2020,июнь,10";
        var partial = new QueryLog.Retrieved("a.csv", months, 1, 1);
        var full = new QueryLog.Retrieved("a.csv", months + "\n2020,ИТОГО,27", 1, 1);
        assertTrue(CitationRepair.source(QUESTION, CLAIM, List.of(partial)).isEmpty());
        assertTrue(CitationRepair.source(QUESTION, CLAIM, List.of(full)).isEmpty());
        assertEquals(Optional.of("a.csv"), CitationRepair.source(QUESTION, CLAIM.replace("17", "27"), List.of(full)));
    }

    @Test
    void rejectsWrongColumnPeriodAndExtraClaims() {
        for (String claim : List.of(CLAIM.replace("17", "5"), CLAIM.replace("2020", "2021"),
                CLAIM + " Срок продлён.", CLAIM.replace("принято", "не принято"))) {
            assertTrue(CitationRepair.source(QUESTION, claim, List.of(table)).isEmpty());
        }
    }
}
