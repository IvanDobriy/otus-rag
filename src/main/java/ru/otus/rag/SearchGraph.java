package ru.otus.rag;

import java.util.regex.Pattern;

final class SearchGraph {
    enum Type { EXACT, LINKED, CURRENT, DESCRIPTIVE, FUSION }

    record Node(int id, Integer parent, String query, Type type, boolean embedding,
                int bm25Count, int vectorCount, int resultCount) {
        Node after(int previous) {
            return new Node(previous + 1, previous, query, type, embedding, bm25Count, vectorCount, resultCount);
        }
    }

    private static final Pattern CURRENT = Pattern.compile("(?iuU)\\b(?:актуальн|действующ|текущ|современн|последн)\\p{L}*");
    private static final Pattern LINKED = Pattern.compile(
            "(?iuU)(?:,\\s*(?:где|котор\\p{L}*|чей|чья|чьё|чьи)\\b|\\b(?:в момент|в день|на дату|на момент)\\b)");
    private static final Pattern EXACT = Pattern.compile(
            "(?U)«[^»]+»|\"[^\"]+\"|\\b\\d{4}\\b|\\b\\p{L}+-?\\d+\\p{L}*\\b|\\b\\p{Lu}{2,}\\b|"
                    + "(?<=\\s)\\p{Lu}\\p{Ll}{2,}\\b");

    private SearchGraph() {}

    static Type classify(String query, String requiredText) {
        if (!requiredText.isBlank()) {
            return Type.EXACT;
        }
        if (CURRENT.matcher(query).find()) {
            return Type.CURRENT;
        }
        if (LINKED.matcher(query).find()) {
            return Type.LINKED;
        }
        return EXACT.matcher(query).find() ? Type.EXACT : Type.DESCRIPTIVE;
    }
}
