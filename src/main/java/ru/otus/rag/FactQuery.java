package ru.otus.rag;

import java.util.Map;
import java.util.regex.Pattern;

final class FactQuery {
    private static final Pattern WHERE = Pattern.compile("(?iuU),\\s*где\\s+");
    private static final Pattern NAME = Pattern.compile("«[^»\\n]{2,100}»");

    private FactQuery() {}

    static String refine(Search.Result result, Map<String, String> titles) {
        String question = result.graph().getFirst().query();
        var where = WHERE.matcher(question);
        boolean location = where.find();
        String focus = location ? question.substring(where.end()) : question;
        var terms = Search.terms(focus, true).counts().keySet();
        int best = 1;
        String refined = "";
        for (var hit : result.hits()) {
            String title = titles.getOrDefault(hit.file(), "");
            for (String part : hit.text().split("[\\r\\n]+|(?<=[.!?])\\s+")) {
                String quote = part.strip();
                if (quote.length() < 8 || quote.length() > 240) {
                    continue;
                }
                var words = Search.terms(quote, true).counts().keySet();
                int overlap = (int) terms.stream().filter(words::contains).count();
                if (overlap <= best) {
                    continue;
                }
                String query = question;
                var name = NAME.matcher(title);
                if (location && name.find()) {
                    String object = name.group();
                    if (!name.find()) {
                        query = question.substring(0, where.start()) + " " + object + "?";
                    }
                }
                refined = query + "\n" + quote;
                best = overlap;
            }
        }
        return refined;
    }
}
