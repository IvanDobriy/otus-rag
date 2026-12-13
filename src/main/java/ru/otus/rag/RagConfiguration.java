package ru.otus.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class RagConfiguration {
    @Bean
    Search search(ObjectMapper mapper, RagApplication.Settings settings) throws IOException {
        var chunks = DocumentIndex.load(mapper, settings.docs(), settings.index(), settings.chunkChars());
        return new Search(chunks, settings.ranking(), settings.stemming(), settings.questionBoost());
    }

    @Bean
    ModelUsageListener usageListener() {
        return new ModelUsageListener();
    }

    @Bean
    ChatModel chatModel(RagApplication.Settings settings, ModelUsageListener listener) {
        String url = settings.baseUrl().replaceAll("/+$", "");
        if (!java.net.URI.create(url).getPath().endsWith("/v1")) {
            url += "/v1";
        }
        return OpenAiChatModel.builder()
                .baseUrl(url)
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

    @Bean
    QueryLog queryLog(ObjectMapper mapper, RagApplication.Settings settings) throws IOException {
        return new QueryLog(mapper, settings.log());
    }
}
