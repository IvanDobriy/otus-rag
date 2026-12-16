package ru.otus.rag;

import java.nio.file.Path;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({RagApplication.Settings.class, RagApplication.EmbeddingSettings.class})
public class RagApplication {
    public static void main(String[] args) {
        SpringApplication.run(RagApplication.class, args);
    }

    @ConfigurationProperties("rag.embedding")
    public record EmbeddingSettings(String baseUrl, String model, double minScore, boolean cache) {}

    @ConfigurationProperties("rag")
    public record Settings(Path docs, Path index, Path log, Search.Ranking ranking, boolean stemming,
                           int maxResults, int chunkChars, double questionBoost, String baseUrl, String model) {
        public Settings {
            if (!Double.isFinite(questionBoost) || questionBoost < 1) {
                throw new IllegalArgumentException("rag.question-boost must be finite and at least 1");
            }
            if (maxResults < 1 || chunkChars < 200 || chunkChars > 3000) {
                throw new IllegalArgumentException("rag.max-results must be positive and rag.chunk-chars in 200..3000");
            }
        }
    }
}
