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
import java.util.function.Function;

final class DocumentIndex {
    private static final Set<String> EXTENSIONS = Set.of("md", "txt", "csv", "json", "yaml", "yml");
    private static final int SCHEMA = 2;

    record Entry(String sha256, List<CachedChunk> chunks) {}
    record CachedChunk(String text, Search.Terms exact, Search.Terms stemmed) {
        CachedChunk(String text) {
            this(text, Search.terms(text, false), Search.terms(text, true));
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
                text -> split(text, chunkChars, chunkChars / 6).stream().map(CachedChunk::new).toList());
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
                            Function<String, List<CachedChunk>> prepare) {
        Map<String, Entry> old = Map.of();
        if (previous != null && previous.schema() == SCHEMA && previous.chunkChars() == chunkChars) {
            old = previous.files();
        }
        Map<String, Entry> result = new LinkedHashMap<>();
        for (var file : files.entrySet()) {
            String hash = sha256(file.getValue());
            Entry cached = old.get(file.getKey());
            if (cached == null || !hash.equals(cached.sha256())) {
                String text = new String(file.getValue(), StandardCharsets.UTF_8);
                cached = new Entry(hash, prepare.apply(text));
            }
            result.put(file.getKey(), cached);
        }
        return new Snapshot(SCHEMA, chunkChars, result);
    }

    static List<String> split(String text, int limit, int overlap) {
        List<String> chunks = new ArrayList<>();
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
            String chunk = text.substring(start, end).strip();
            if (!chunk.isEmpty()) {
                chunks.add(chunk);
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
