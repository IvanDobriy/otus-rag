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
    public record EmbeddingSettings(String baseUrl, String model) {}

    @ConfigurationProperties("rag")
    public record Settings(Path docs, Path index, Path log, String baseUrl, String model) {}
}
