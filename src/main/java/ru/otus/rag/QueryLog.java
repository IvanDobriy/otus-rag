package ru.otus.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

final class QueryLog {
    private final ObjectMapper mapper;
    private final Path path;

    QueryLog(ObjectMapper mapper, Path path) throws IOException {
        this.mapper = mapper;
        this.path = path;
        Files.createDirectories(path.toAbsolutePath().getParent());
    }

    synchronized void append(Entry entry) {
        try {
            Files.writeString(path, mapper.writeValueAsString(entry) + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException error) {
            throw new UncheckedIOException("Не удалось записать запрос", error);
        }
    }

    record Retrieved(String file, String chunk_text, double score, int rank) {}
    record StepError(String step, String reason) {}
    record Entry(String timestamp, String question, java.util.List<String> queries,
                 java.util.List<Search.Hit> found, java.util.List<Retrieved> retrieved_chunks,
                 String answer, java.util.List<String> sources, ModelUsageListener.Usage token_usage,
                 long latency_ms, java.util.List<SearchGraph.Node> graph,
                 String raw_answer, String refusal_reason, boolean citation_repaired, boolean evidence_checked,
                 java.util.List<StepError> step_errors, Boolean answer_supported) {}
}
