package ru.otus.rag;

import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.model.chat.listener.ChatModelResponseContext;

final class ModelUsageListener implements ChatModelListener {
    record Usage(Integer input, Integer output, Integer total) {}

    private final ThreadLocal<Usage> usage = new ThreadLocal<>();

    @Override
    public void onResponse(ChatModelResponseContext context) {
        var tokens = context.chatResponse().tokenUsage();
        if (tokens != null) {
            usage.set(new Usage(tokens.inputTokenCount(), tokens.outputTokenCount(), tokens.totalTokenCount()));
        }
    }

    Usage take() {
        Usage result = usage.get();
        usage.remove();
        return result;
    }
}
