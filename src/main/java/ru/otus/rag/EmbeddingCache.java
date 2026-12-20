package ru.otus.rag;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class EmbeddingCache {
    private static final int SCHEMA = 1;

    record Snapshot(int schema, String endpoint, String model, Map<String, float[]> vectors) {}

    private int generatedCount;
    private final ObjectMapper mapper;
    private final Path path;
    private final String endpoint;
    private final String modelName;
    private final Map<String, float[]> previous;
    private final Map<String, float[]> current = new LinkedHashMap<>();

    EmbeddingCache(ObjectMapper mapper, Path path, String endpoint, String modelName) throws IOException {
        this.mapper = mapper;
        this.path = path;
        this.endpoint = endpoint;
        this.modelName = modelName;
        Snapshot snapshot = null;
        if (Files.exists(path)) {
            try {
                snapshot = mapper.readValue(path.toFile(), Snapshot.class);
            } catch (JsonProcessingException ignored) {
                // An unreadable snapshot can be regenerated from the corpus.
            }
        }
        previous = snapshot != null && snapshot.schema() == SCHEMA && endpoint.equals(snapshot.endpoint())
                && modelName.equals(snapshot.model()) && valid(snapshot.vectors()) ? snapshot.vectors() : Map.of();
    }

    List<Embedding> embed(List<TextSegment> segments, EmbeddingModel model) {
        Map<String, TextSegment> missing = new LinkedHashMap<>();
        List<String> keys = new ArrayList<>();
        for (var segment : segments) {
            String key = DocumentIndex.sha256(segment.text().getBytes(StandardCharsets.UTF_8));
            keys.add(key);
            float[] cached = previous.get(key);
            if (cached != null) {
                current.putIfAbsent(key, cached);
            } else if (!current.containsKey(key)) {
                missing.putIfAbsent(key, segment);
            }
        }
        if (!missing.isEmpty()) {
            var generated = model.embedAll(List.copyOf(missing.values())).content();
            var embeddings = generated.iterator();
            for (String key : missing.keySet()) {
                current.put(key, embeddings.next().vector());
                generatedCount++;
            }
        }
        return keys.stream().map(key -> Embedding.from(current.get(key))).toList();
    }

    int generatedCount() {
        return generatedCount;
    }

    int cachedCount() {
        return current.size() - generatedCount;
    }

    void save() throws IOException {
        if (Files.exists(path) && current.equals(previous)) {
            return;
        }
        Path parent = Files.createDirectories(path.toAbsolutePath().getParent());
        Path temporary = Files.createTempFile(parent, "vectors-", ".json");
        try {
            mapper.writeValue(temporary.toFile(), new Snapshot(SCHEMA, endpoint, modelName, current));
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static boolean valid(Map<String, float[]> vectors) {
        if (vectors == null) {
            return false;
        }
        int dimension = 0;
        for (float[] vector : vectors.values()) {
            if (vector == null || vector.length == 0 || (dimension != 0 && vector.length != dimension)) {
                return false;
            }
            dimension = vector.length;
            for (float value : vector) {
                if (!Float.isFinite(value)) {
                    return false;
                }
            }
        }
        return true;
    }
}
