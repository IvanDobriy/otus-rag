package ru.otus.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

final class DocumentIndex {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(DocumentIndex.class);
    private static final Set<String> EXTENSIONS = Set.of("md", "txt", "csv", "json", "yaml", "yml");
    private static final int SCHEMA = 5;

    record Entry(String sha256, List<CachedChunk> chunks) {}
    record SearchCopy(String sourceText, String searchText, Search.Terms stemmed) {
        SearchCopy(String sourceText, String searchText) {
            this(sourceText, searchText, Search.terms(searchText, true));
        }
    }
    record CachedChunk(String text, Search.Terms stemmed, SearchCopy copy) {
        CachedChunk(String text) {
            this(text, null);
        }

        CachedChunk(String text, SearchCopy copy) {
            this(text, Search.terms(text, true), copy);
        }
    }
    record Range(int start, int end) {
        String text(String source) {
            return source.substring(start, end).strip();
        }
    }
    record Snapshot(int schema, int chunkChars, Map<String, Entry> files) {}
    record Chunk(String file, CachedChunk cached) {
        Chunk(String file, String text) {
            this(file, new CachedChunk(text));
        }

        String text() {
            return cached.text();
        }
    }

    static List<Chunk> load(ObjectMapper mapper, Path docs, Path cache, int chunkChars) throws IOException {
        Snapshot previous = null;
        if (Files.exists(cache)) {
            try {
                previous = mapper.readValue(cache.toFile(), Snapshot.class);
            } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) {
                // A stale or incomplete cache can always be rebuilt from the documents.
            }
        }
        Map<String, byte[]> current = new LinkedHashMap<>();
        try (var paths = Files.walk(docs)) {
            for (Path path : paths.filter(Files::isRegularFile).sorted().toList()) {
                var name = docs.relativize(path).toString().replace(path.getFileSystem().getSeparator(), "/");
                if (EXTENSIONS.contains(name.substring(name.lastIndexOf('.') + 1))) {
                    current.put(name, Files.readAllBytes(path));
                }
            }
        }
        Snapshot updated = refresh(previous, current, chunkChars,
                (name, text) -> {
                    var ranges = ranges(text, chunkChars, chunkChars / 6);
                    if (name.endsWith(".csv")) {
                        return CsvSearchCopy.prepare(text, ranges);
                    }
                    return ranges.stream().map(range -> new CachedChunk(range.text(text))).toList();
                });
        if (!updated.equals(previous)) {
            Path parent = Files.createDirectories(cache.toAbsolutePath().getParent());
            Path temporary = Files.createTempFile(parent, "chunks-", ".json");
            try {
                mapper.writeValue(temporary.toFile(), updated);
                Files.move(temporary, cache, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
        return updated.files().entrySet().stream()
                .flatMap(file -> file.getValue().chunks().stream().map(text -> new Chunk(file.getKey(), text)))
                .toList();
    }

    static Snapshot refresh(Snapshot previous, Map<String, byte[]> files, int chunkChars,
                            BiFunction<String, String, List<CachedChunk>> prepare) {
        Map<String, Entry> old = Map.of();
        if (previous != null && previous.schema() == SCHEMA && previous.chunkChars() == chunkChars) {
            old = previous.files();
        }
        long started = System.nanoTime();
        long total = files.keySet().stream().filter(name -> name.endsWith(".csv")).count();
        LOG.info("CSV: начало индексации, файлов {}", total);
        int processed = 0;
        int reused = 0;
        Map<String, Entry> result = new LinkedHashMap<>();
        for (var file : files.entrySet()) {
            String hash = sha256(file.getValue());
            Entry cached = old.get(file.getKey());
            boolean hit = cached != null && hash.equals(cached.sha256());
            if (!hit) {
                String text = new String(file.getValue(), StandardCharsets.UTF_8);
                cached = new Entry(hash, prepare.apply(file.getKey(), text));
            }
            result.put(file.getKey(), cached);
            if (file.getKey().endsWith(".csv")) {
                processed++;
                if (hit) {
                    reused++;
                }
                LOG.info("CSV: обработано {}/{} — {} ({}), фрагментов {}", processed, total,
                        file.getKey(), hit ? "из кеша" : "индексация", cached.chunks().size());
            }
        }
        LOG.info("CSV: индексация завершена, файлов {}, из кеша {}, время {} мс",
                processed, reused, java.time.Duration.ofNanos(System.nanoTime() - started).toMillis());
        return new Snapshot(SCHEMA, chunkChars, result);
    }

    static List<String> split(String text, int limit, int overlap) {
        return ranges(text, limit, overlap).stream().map(range -> range.text(text)).toList();
    }

    private static List<Range> ranges(String text, int limit, int overlap) {
        List<Range> chunks = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(start + limit, text.length());
            if (end < text.length()) {
                int newline = text.lastIndexOf('\n', end);
                if (newline > start + limit * 2 / 3) {
                    end = newline + 1;
                }
                if (Character.isHighSurrogate(text.charAt(end - 1))) {
                    end--;
                }
            }
            var range = new Range(start, end);
            if (!range.text(text).isEmpty()) {
                chunks.add(range);
            }
            if (end == text.length()) {
                break;
            }
            start = end - overlap;
            if (Character.isLowSurrogate(text.charAt(start))) {
                start--;
            }
        }
        return chunks;
    }

    static String sha256(byte[] input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
