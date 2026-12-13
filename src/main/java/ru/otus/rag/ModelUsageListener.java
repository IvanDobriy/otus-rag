package ru.otus.rag;

import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.model.chat.listener.ChatModelResponseContext;
import dev.langchain4j.model.output.TokenUsage;

final class ModelUsageListener implements ChatModelListener {
    record Usage(Integer input, Integer output, Integer total) {}

    private final ThreadLocal<TokenUsage> usage = new ThreadLocal<>();

    @Override
    public void onResponse(ChatModelResponseContext context) {
        var tokens = context.chatResponse().tokenUsage();
        if (tokens != null) {
            usage.set(TokenUsage.sum(usage.get(), tokens));
        }
    }

    Usage take() {
        TokenUsage result = usage.get();
        usage.remove();
        return result == null ? null : new Usage(result.inputTokenCount(), result.outputTokenCount(), result.totalTokenCount());
    }
}
