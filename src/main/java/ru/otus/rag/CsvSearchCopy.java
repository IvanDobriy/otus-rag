package ru.otus.rag;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.StringJoiner;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.slf4j.LoggerFactory;

final class CsvSearchCopy {
    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder().setCommentMarker('#').get();

    private CsvSearchCopy() {}

    static List<DocumentIndex.CachedChunk> prepare(String source, List<DocumentIndex.Range> ranges,
                                                   CsvAliasGenerator generator) {
        try (var parser = FORMAT.parse(new StringReader(source))) {
            var records = parser.getRecords();
            if (records.size() > 1 && records.getFirst().size() > 1) {
                var header = records.getFirst();
                List<List<String>> aliases = generator == null ? List.of() : generator.generate(
                        header.toList(), bounded(header.getComment(), 1000),
                        records.stream().skip(1).filter(row -> row.size() == header.size()).limit(3)
                                .map(row -> row.toList().stream().map(value -> bounded(value, 120)).toList())
                                .toList());
                return ranges.stream().map(range -> copy(source, range, records, aliases)).toList();
            }
        } catch (IOException | UncheckedIOException error) {
            LoggerFactory.getLogger(CsvSearchCopy.class).warn("CSV enrichment failed; indexing as text", error);
        }
        return ranges.stream().map(range -> new DocumentIndex.CachedChunk(range.text(source))).toList();
    }

    private static DocumentIndex.CachedChunk copy(String source, DocumentIndex.Range range,
                                                  List<CSVRecord> records, List<List<String>> aliases) {
        String raw = range.text(source);
        var header = records.getFirst();
        int dataStart = Math.toIntExact(records.get(1).getCharacterPosition());
        StringBuilder search = new StringBuilder();
        var terms = new LinkedHashSet<String>();
        int cursor = range.start();
        for (int i = 1; i < records.size(); i++) {
            var row = records.get(i);
            int start = Math.toIntExact(row.getCharacterPosition());
            int end = i + 1 < records.size()
                    ? Math.toIntExact(records.get(i + 1).getCharacterPosition()) : source.length();
            if (start >= cursor && end <= range.end() && row.size() == header.size() && row.getComment() == null) {
                search.append(source, cursor, start).append(labelledRow(header, row)).append('\n');
                for (int column = 0; column < aliases.size(); column++) {
                    if (!row.get(column).isBlank()) {
                        terms.addAll(aliases.get(column));
                    }
                }
                cursor = end;
            }
        }
        if (cursor == range.start()) {
            return new DocumentIndex.CachedChunk(raw);
        }
        search.append(source, cursor, range.end());
        if (!terms.isEmpty()) {
            search.append('\n').append(String.join("; ", terms));
        }
        String context = range.start() == 0 ? raw : source.substring(0, dataStart).stripTrailing() + "\n" + raw;
        return new DocumentIndex.CachedChunk(raw, new DocumentIndex.SearchCopy(context, search.toString().strip()));
    }

    private static String bounded(String text, int limit) {
        return text == null ? "" : text.codePoints().limit(limit)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }

    private static String labelledRow(CSVRecord header, CSVRecord row) {
        var result = new StringJoiner("; ");
        for (int i = 0; i < row.size(); i++) {
            String value = row.get(i).strip();
            if (!value.isEmpty()) {
                String label = header.get(i).replace('_', ' ').strip();
                result.add(label.isEmpty() ? value : label + ": " + value);
            }
        }
        return result.toString();
    }
}
