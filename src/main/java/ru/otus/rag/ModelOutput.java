package ru.otus.rag;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.FinishReason;
import java.util.function.Supplier;

final class ModelOutput {
    private ModelOutput() {}

    static String text(Supplier<ChatResponse> call) {
        ChatResponse response;
        try {
            response = call.get();
        } catch (RuntimeException error) {
            throw new Failure("model_request_failed", error);
        }
        if (response != null && response.finishReason() == FinishReason.LENGTH) {
            throw new Failure("model_truncated", null);
        }
        String text = response == null || response.aiMessage() == null ? null : response.aiMessage().text();
        if (text == null || text.isBlank()) {
            throw new Failure("model_empty", null);
        }
        return text;
    }

    static JsonNode object(ObjectMapper mapper, String text) {
        try {
            JsonNode result = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(text);
            if (result == null || !result.isObject()) {
                throw new Failure("model_invalid_json", null);
            }
            return result;
        } catch (JsonProcessingException error) {
            throw new Failure("model_invalid_json", error);
        }
    }

    static final class Failure extends RuntimeException {
        Failure(String reason, Throwable cause) {
            super(reason, cause);
        }
    }
}
