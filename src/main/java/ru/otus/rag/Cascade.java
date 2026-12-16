package ru.otus.rag;

import java.util.Set;

final class Cascade {
    private static final Set<String> QUESTION_WORDS = Set.of("какова", "какой", "каков", "каково", "какие",
            "каком", "какого", "чем", "чего", "какую", "каковы", "какая", "каким");

    private Cascade() {}

    static boolean confident(Search.Result result, boolean stemming) {
        if (result.hits().isEmpty() || result.graph().isEmpty() || result.stepHits().size() != 1
                || result.questionParts().size() != 1) {
            return false;
        }
        var root = result.graph().getFirst();
        if (root.type() == SearchGraph.Type.CURRENT || root.type() == SearchGraph.Type.LINKED) {
            return false;
        }
        var first = result.hits().getFirst();
        var query = Search.terms(root.query(), false).counts().keySet().stream()
                .filter(term -> !QUESTION_WORDS.contains(term)).toList();
        var terms = Search.terms(String.join(" ", query), stemming).counts().keySet();
        var document = Search.terms(first.text(), stemming).counts().keySet();
        if (terms.size() < 2 || terms.stream().filter(document::contains).count() < 0.75 * terms.size()
                || terms.stream().anyMatch(t -> t.chars().anyMatch(Character::isDigit) && !document.contains(t))) {
            return false;
        }
        if (result.graph().getLast().type() == SearchGraph.Type.FUSION) {
            // A single ranked list contributes at most 1 / 61.
            return first.score() > 1.0 / 61;
        }
        return first.score() >= 4.5 && (result.hits().size() == 1
                || first.score() >= 1.2 * result.hits().get(1).score());
    }
}
