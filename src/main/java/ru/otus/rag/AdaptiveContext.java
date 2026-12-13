package ru.otus.rag;

import java.util.HashSet;
import java.util.List;
import java.util.regex.Pattern;

final class AdaptiveContext {
    private static final int SHORT_LIMIT = 3;
    private static final int MAX_QUESTION_CHARS = 160;
    private static final double MIN_SCORE = 4.5;
    private static final double MIN_SCORE_RATIO = 1.20;
    private static final double MIN_COVERAGE = 0.70;
    private static final Pattern COMPLEX = Pattern.compile(
            "(?iuU)\\b(?:и\\s+(?:кто|когда|где|сколько|как\\p{L}*|в\\s+како\\p{L}*)"
                    + "|актуальн\\p{L}*|действующ\\p{L}*|сравн\\p{L}*|разниц\\p{L}*)\\b");

    private AdaptiveContext() {}

    static List<Search.Hit> select(String question, Search.Result result, boolean stemming) {
        List<Search.Hit> hits = result.hits();
        if (hits.size() <= SHORT_LIMIT || question.length() > MAX_QUESTION_CHARS
                || result.questionParts().size() != 1
                || question.chars().filter(character -> character == '?').count() > 1
                || COMPLEX.matcher(question).find()
                || hits.getFirst().score() < MIN_SCORE
                || hits.getFirst().score() < MIN_SCORE_RATIO * hits.get(SHORT_LIMIT).score()) {
            return hits;
        }

        var terms = Search.terms(question, stemming).counts().keySet();
        if (terms.size() < 3) {
            return hits;
        }
        var missing = new HashSet<>(terms);
        List<Search.Hit> top = hits.subList(0, SHORT_LIMIT);
        for (var hit : top) {
            missing.removeAll(Search.terms(hit.text(), stemming).counts().keySet());
        }
        return terms.size() - missing.size() >= MIN_COVERAGE * terms.size() ? top : hits;
    }
}
