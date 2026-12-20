package ru.otus.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiEmbeddingModel;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class RagConfiguration {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(RagConfiguration.class);

    @Bean
    Search search(ObjectMapper mapper, RagApplication.Settings settings,
                  RagApplication.EmbeddingSettings embedding) throws IOException {
        var chunks = DocumentIndex.load(mapper, settings.docs(), settings.index(), 1100);
        String endpoint = openAiUrl(embedding.baseUrl());
        var model = OpenAiEmbeddingModel.builder()
                .baseUrl(endpoint)
                .apiKey("ollama")
                .modelName(embedding.model())
                .timeout(Duration.ofSeconds(60))
                .maxRetries(0)
                .build();
        long started = System.nanoTime();
        LOG.info("Эмбеддинги: начало построения индекса, модель {}, фрагментов {}", embedding.model(), chunks.size());
        var cache = new EmbeddingCache(mapper,
                settings.index().resolveSibling(settings.index().getFileName() + ".vectors.json"),
                endpoint, embedding.model());
        var vectors = new VectorIndex(chunks, model, 0.55, cache);
        cache.save();
        LOG.info("Эмбеддинги: индекс готов, фрагментов {}, новых векторов {}, из кеша {}, время {} мс",
                chunks.size(), cache.generatedCount(), cache.cachedCount(),
                Duration.ofNanos(System.nanoTime() - started).toMillis());
        return new Search(chunks, vectors);
    }

    @Bean
    ModelUsageListener usageListener() {
        return new ModelUsageListener();
    }

    @Bean
    FollowUpSearch followUpSearch(RagApplication.Settings settings, ModelUsageListener listener) {
        var planningTimeout = Duration.ofSeconds(120);
        var planner = chatBuilder(settings).maxTokens(80).timeout(planningTimeout).listeners(listener).build();
        var dependent = chatBuilder(settings).maxTokens(220).timeout(planningTimeout)
                .responseFormat("json_object").listeners(listener).build();
        return new FollowUpSearch(planner, dependent);
    }

    @Bean
    ChatModel chatModel(RagApplication.Settings settings, ModelUsageListener listener) {
        return chatBuilder(settings).maxTokens(250).timeout(Duration.ofSeconds(205)).listeners(listener).build();
    }

    private static OpenAiChatModel.OpenAiChatModelBuilder chatBuilder(RagApplication.Settings settings) {
        return OpenAiChatModel.builder()
                .baseUrl(openAiUrl(settings.baseUrl()))
                .apiKey("ollama")
                .modelName(settings.model())
                .temperature(0.0)
                .maxRetries(0)
                .customParameters(Map.of("reasoning_effort", "none"));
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
