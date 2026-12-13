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
    private static final Set<String> EXTENSIONS = Set.of("md", "txt", "csv", "json", "yaml", "yml");
    private static final int SCHEMA = 4;

    record Entry(String sha256, List<CachedChunk> chunks) {}
    record SearchCopy(String sourceText, String searchText, Search.Terms exact, Search.Terms stemmed) {
        SearchCopy(String sourceText, String searchText) {
            this(sourceText, searchText, Search.terms(searchText, false), Search.terms(searchText, true));
        }
    }
    record CachedChunk(String text, Search.Terms exact, Search.Terms stemmed, SearchCopy copy) {
        CachedChunk(String text) {
            this(text, null);
        }

        CachedChunk(String text, SearchCopy copy) {
            this(text, Search.terms(text, false), Search.terms(text, true), copy);
        }
    }
    record Range(int start, int end) {
        String text(String source) {
            return source.substring(start, end).strip();
        }
    }
    record Snapshot(int schema, int chunkChars, String aliasKey, Map<String, Entry> files) {}
    record Chunk(String file, CachedChunk cached) {
        Chunk(String file, String text) {
            this(file, new CachedChunk(text));
        }

        String text() {
            return cached.text();
        }
    }

    static List<Chunk> load(ObjectMapper mapper, Path docs, Path cache, int chunkChars) throws IOException {
        return load(mapper, docs, cache, chunkChars, null, "");
    }

    static List<Chunk> load(ObjectMapper mapper, Path docs, Path cache, int chunkChars,
                            CsvAliasGenerator generator, String aliasKey) throws IOException {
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
        Snapshot updated = refresh(previous, current, chunkChars, aliasKey,
                (name, text) -> {
                    var ranges = ranges(text, chunkChars, chunkChars / 6);
                    if (name.endsWith(".csv")) {
                        return CsvSearchCopy.prepare(text, ranges, generator);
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
        return refresh(previous, files, chunkChars, "", prepare);
    }

    private static Snapshot refresh(Snapshot previous, Map<String, byte[]> files, int chunkChars, String aliasKey,
                                    BiFunction<String, String, List<CachedChunk>> prepare) {
        Map<String, Entry> old = Map.of();
        if (previous != null && previous.schema() == SCHEMA && previous.chunkChars() == chunkChars) {
            old = previous.files();
        }
        Map<String, Entry> result = new LinkedHashMap<>();
        for (var file : files.entrySet()) {
            String hash = sha256(file.getValue());
            Entry cached = old.get(file.getKey());
            boolean changedAliases = file.getKey().endsWith(".csv") && previous != null
                    && !aliasKey.equals(previous.aliasKey());
            if (cached == null || !hash.equals(cached.sha256()) || changedAliases) {
                String text = new String(file.getValue(), StandardCharsets.UTF_8);
                cached = new Entry(hash, prepare.apply(file.getKey(), text));
            }
            result.put(file.getKey(), cached);
        }
        return new Snapshot(SCHEMA, chunkChars, aliasKey, result);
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

    private static String sha256(byte[] input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
