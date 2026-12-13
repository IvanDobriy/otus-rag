package ru.otus.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiEmbeddingModel;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class RagConfiguration {
    @Bean
    Search search(ObjectMapper mapper, RagApplication.Settings settings,
                  RagApplication.EmbeddingSettings embedding,
                  @Value("${rag.csv-labels}") boolean csvLabels) throws IOException {
        var chunks = DocumentIndex.load(mapper, settings.docs(), settings.index(), settings.chunkChars());
        VectorIndex vectors = null;
        if (settings.ranking() == Search.Ranking.EMBEDDING) {
            var model = OpenAiEmbeddingModel.builder()
                    .baseUrl(openAiUrl(embedding.baseUrl()))
                    .apiKey("ollama")
                    .modelName(embedding.model())
                    .timeout(Duration.ofSeconds(60))
                    .maxRetries(0)
                    .build();
            vectors = new VectorIndex(chunks, model, embedding.minScore());
        }
        return new Search(chunks, settings.ranking(), settings.stemming(), settings.questionBoost(), vectors, csvLabels);
    }

    @Bean
    ModelUsageListener usageListener() {
        return new ModelUsageListener();
    }

    @Bean
    ChatModel chatModel(RagApplication.Settings settings, ModelUsageListener listener) {
        return OpenAiChatModel.builder()
                .baseUrl(openAiUrl(settings.baseUrl()))
                .apiKey("ollama")
                .modelName(settings.model())
                .maxTokens(250)
                .temperature(0.0)
                .maxRetries(0)
                .timeout(Duration.ofSeconds(285))
                .customParameters(Map.of("think", false))
                .listeners(listener)
                .build();
    }

    private static String openAiUrl(String baseUrl) {
        String url = baseUrl.replaceAll("/+$", "");
        return java.net.URI.create(url).getPath().endsWith("/v1") ? url : url + "/v1";
    }

    @Bean
    QueryLog queryLog(ObjectMapper mapper, RagApplication.Settings settings) throws IOException {
        return new QueryLog(mapper, settings.log());
    }
}
