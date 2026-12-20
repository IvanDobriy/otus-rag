package ru.otus.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class IndexProgressTest {
    @Test
    void reportsColdAndCachedIndexing(@TempDir Path temp, CapturedOutput output) throws Exception {
        Path docs = Files.createDirectory(temp.resolve("docs"));
        Files.writeString(docs.resolve("sample.csv"), "name,value\nitem,42\n");
        var settings = new RagApplication.Settings(docs, temp.resolve("chunks.json"), temp.resolve("log"), "", "");
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/embeddings", exchange -> {
            try (exchange) {
                byte[] body = """
                        {"data":[{"index":0,"embedding":[0.1,0.2]}],"usage":{"prompt_tokens":4,"total_tokens":4}}
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        var embedding = new RagApplication.EmbeddingSettings("http://127.0.0.1:" + server.getAddress().getPort(), "test");
        var configuration = new RagConfiguration();
        server.start();
        try {
            configuration.search(new ObjectMapper(), settings, embedding);
        } finally {
            server.stop(0);
        }
        assertThat(output.getAll()).containsSubsequence("CSV: начало", "CSV: обработано 1/1", "CSV: индексация завершена",
                "Эмбеддинги: начало", "Эмбеддинги: обработано 1/1 фрагментов (100%)",
                "Эмбеддинги: индекс готов, фрагментов 1, новых векторов 1, из кеша 0");
        configuration.search(new ObjectMapper(), settings, embedding);
        assertThat(output.getAll()).contains("sample.csv (из кеша)",
                "Эмбеддинги: индекс готов, фрагментов 1, новых векторов 0, из кеша 1");
    }
}
