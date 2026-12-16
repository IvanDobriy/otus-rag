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
                  @Value("${rag.csv-labels}") boolean csvLabels,
                  @Value("${rag.csv-aliases}") boolean csvAliases) throws IOException {
        CsvAliasGenerator aliases = null;
        String aliasKey = "";
        if (settings.ranking().usesBm25() && csvLabels && csvAliases) {
            aliases = new CsvAliasGenerator(mapper, chatBuilder(settings)
                    .maxTokens(900)
                    .timeout(Duration.ofSeconds(60))
                    .responseFormat("json_object")
                    .build());
            aliasKey = CsvAliasGenerator.VERSION + ":" + settings.model();
        }
        var chunks = DocumentIndex.load(mapper, settings.docs(), settings.index(), settings.chunkChars(),
                aliases, aliasKey);
        VectorIndex vectors = null;
        if (settings.ranking() == Search.Ranking.EMBEDDING || settings.ranking() == Search.Ranking.HYBRID) {
            String endpoint = openAiUrl(embedding.baseUrl());
            var model = OpenAiEmbeddingModel.builder()
                    .baseUrl(endpoint)
                    .apiKey("ollama")
                    .modelName(embedding.model())
                    .timeout(Duration.ofSeconds(60))
                    .maxRetries(0)
                    .build();
            var cache = embedding.cache() ? new EmbeddingCache(mapper,
                    settings.index().resolveSibling(settings.index().getFileName() + ".vectors.json"),
                    endpoint, embedding.model()) : null;
            vectors = new VectorIndex(chunks, model, embedding.minScore(), cache);
            if (cache != null) {
                cache.save();
            }
        }
        return new Search(chunks, settings.ranking(), settings.stemming(), settings.questionBoost(), vectors, csvLabels);
    }

    @Bean
    ModelUsageListener usageListener() {
        return new ModelUsageListener();
    }

    @Bean
    FollowUpSearch followUpSearch(RagApplication.Settings settings, ModelUsageListener listener,
                                  @Value("${rag.follow-up}") boolean enabled,
                                  @Value("${rag.dependent-search}") boolean dependent) {
        ChatModel planner = enabled && settings.ranking().usesBm25()
                ? chatBuilder(settings).maxTokens(80).timeout(Duration.ofSeconds(20)).listeners(listener).build()
                : null;
        ChatModel dependentPlanner = dependent && settings.ranking().usesBm25()
                ? chatBuilder(settings).maxTokens(220).timeout(Duration.ofSeconds(40))
                        .responseFormat("json_object").listeners(listener).build()
                : null;
        return new FollowUpSearch(planner, dependentPlanner);
    }

    @Bean
    ChatModel chatModel(RagApplication.Settings settings, ModelUsageListener listener,
                       @Value("${rag.follow-up}") boolean followUp,
                       @Value("${rag.dependent-search}") boolean dependent) {
        int timeout = followUp && settings.ranking().usesBm25() ? 270 : 285;
        if (dependent && settings.ranking().usesBm25()) {
            timeout = 205;
        }
        return chatBuilder(settings).maxTokens(250).timeout(Duration.ofSeconds(timeout)).listeners(listener).build();
    }

    private static OpenAiChatModel.OpenAiChatModelBuilder chatBuilder(RagApplication.Settings settings) {
        return OpenAiChatModel.builder()
                .baseUrl(openAiUrl(settings.baseUrl()))
                .apiKey("ollama")
                .modelName(settings.model())
                .temperature(0.0)
                .maxRetries(0)
                .customParameters(Map.of("think", false));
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
