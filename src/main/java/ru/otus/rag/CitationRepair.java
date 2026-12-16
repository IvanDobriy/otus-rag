package ru.otus.rag;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.apache.commons.csv.CSVFormat;

final class CitationRepair {
    private static final CSVFormat CSV = CSVFormat.DEFAULT.builder().setCommentMarker('#').get();
    private static final Pattern NUMBER = Pattern.compile("(?<![\\p{L}\\d])[+-]?\\d+(?:[.,]\\d+)?(?![\\p{L}\\d])");
    private static final Pattern TOTAL = Pattern.compile("(?iuU)^(итого|всего|total)$");
    private static final Pattern IDENTIFIER = Pattern.compile("(?iuU)\\b[0-9]+\\p{L}+\\b");
    private static final Pattern NEGATION = Pattern.compile("(?iuU)\\b(не|нет|ни|без)\\b");

    private CitationRepair() {}

    static Optional<String> source(String question, String answer, List<QueryLog.Retrieved> context) {
        String claim = answer.strip().replaceFirst("[.!?]$", "").strip();
        if (claim.isBlank() || NEGATION.matcher(claim).find()) {
            return Optional.empty();
        }
        var files = new LinkedHashSet<String>();
        for (var hit : context) {
            boolean supported = hit.file().toLowerCase(Locale.ROOT).endsWith(".csv")
                    ? supportsRow(question, claim, hit.chunk_text())
                    : hit.chunk_text().lines().anyMatch(line -> line.strip().replaceFirst("[.!?]$", "")
                            .equalsIgnoreCase(claim));
            if (supported) {
                files.add(hit.file());
            }
        }
        return files.size() == 1 ? Optional.of(files.getFirst()) : Optional.empty();
    }

    private static Set<String> numbers(String text) {
        var values = new LinkedHashSet<String>();
        NUMBER.matcher(text).results().forEach(match -> values.add(match.group()));
        return values;
    }

    private static boolean supportsRow(String question, String claim, String text) {
        var keys = numbers(question);
        var values = numbers(claim);
        if (keys.isEmpty() || !values.containsAll(keys) || claim.matches("(?s).*[.!?]\\s+.*")) {
            return false;
        }
        values.removeAll(keys);
        if (values.size() != 1) {
            return false;
        }
        var terms = Search.terms(claim, true).counts().keySet();
        var requested = Search.terms(question, true).counts().keySet();
        var extra = new LinkedHashSet<>(terms);
        extra.removeAll(requested);
        extra.removeAll(values);
        if (!extra.isEmpty()) {
            return false;
        }
        try (var parser = CSV.parse(new StringReader(text))) {
            var rows = parser.getRecords();
            if (rows.isEmpty()) {
                return false;
            }
            var header = rows.getFirst();
            String description = header.getComment() == null ? "" : header.getComment();
            var matching = rows.stream().skip(1)
                    .filter(row -> row.size() == header.size() && row.toList().containsAll(keys))
                    .filter(row -> {
                        String scope = description + " " + String.join(" ", row.toList());
                        var identifiers = IDENTIFIER.matcher(scope).results()
                                .map(m -> m.group().toLowerCase(Locale.ROOT)).toList();
                        return IDENTIFIER.matcher(question).results()
                                .allMatch(m -> identifiers.contains(m.group().toLowerCase(Locale.ROOT)));
                    }).toList();
            if (matching.size() > 1) {
                matching = matching.stream().filter(row -> row.toList().stream()
                        .anyMatch(cell -> TOTAL.matcher(cell.strip()).matches())).toList();
            }
            if (matching.size() != 1) {
                return false;
            }
            var row = matching.getFirst();
            for (int i = 0; i < row.size(); i++) {
                if (values.contains(row.get(i).strip())) {
                    var field = Search.terms(header.get(i), true).counts().keySet();
                    if (!field.isEmpty() && terms.containsAll(field) && requested.containsAll(field)) {
                        return true;
                    }
                }
            }
        } catch (IOException | UncheckedIOException ignored) {
            // A partial or malformed table cannot establish a citation.
        }
        return false;
    }
}
