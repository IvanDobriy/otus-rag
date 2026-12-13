package ru.otus.rag;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class Search {
    enum Ranking { SIMPLE, BM25, GREP }

    record Hit(String file, String text, double score) {}
    record Result(List<String> queries, List<String> questionParts, List<Hit> hits) {}
    private record Indexed(DocumentIndex.Chunk chunk, Map<String, Integer> counts, int length) {}
    private record Candidate(int part, Hit hit) {}

    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");
    private static final Pattern SUFFIX = Pattern.compile(
            "(иями|ями|ами|ого|ему|ому|ыми|ими|ая|яя|ое|ее|ые|ие|ий|ый|ой|ом|ям|ах|ях|ов|ев|ам|ем|ии|ия|ию|ей|[аеиоуыюяь])$");
    private static final Set<String> STOP = Set.of(
            "что", "это", "как", "или", "для", "где", "кто", "какой", "какая", "какие", "когда",
            "есть", "был", "была", "были", "его", "она", "они", "чем", "при", "над", "так", "из", "по",
            "же", "до", "на", "за", "от", "об", "под", "про", "который", "сколько");

    private final Ranking ranking;
    private final boolean stemming;
    private final List<Indexed> documents;
    private final List<DocumentIndex.Chunk> lines;
    private final Map<String, Integer> frequencies = new HashMap<>();
    private final double averageLength;

    Search(List<DocumentIndex.Chunk> chunks, Ranking ranking, boolean stemming) {
        this.ranking = ranking;
        this.stemming = stemming;
        documents = chunks.stream().map(chunk -> {
            List<String> words = words(chunk.text());
            Map<String, Integer> counts = new HashMap<>();
            words.forEach(word -> counts.merge(word, 1, Integer::sum));
            counts.keySet().forEach(word -> frequencies.merge(word, 1, Integer::sum));
            return new Indexed(chunk, counts, words.size());
        }).toList();
        lines = chunks.stream().flatMap(chunk -> chunk.text().lines()
                .map(line -> new DocumentIndex.Chunk(chunk.file(), line))).distinct().toList();
        averageLength = Math.max(1, documents.stream().mapToInt(Indexed::length).average().orElse(1));
    }

    Result find(String question, int limit, boolean grep) {
        List<String> parts = DocumentIndex.split(question, 2500, 250);
        List<String> queries = new ArrayList<>();
        Map<DocumentIndex.Chunk, Candidate> candidates = new HashMap<>();
        boolean literal = grep || ranking == Ranking.GREP;
        for (int i = 0; i < parts.size(); i++) {
            Set<String> terms = new LinkedHashSet<>(literal ? literalWords(parts.get(i)) : words(parts.get(i)));
            if (terms.isEmpty()) {
                continue;
            }
            queries.add(String.join(" ", terms));
            if (literal) {
                for (var line : lines) {
                    String normalized = line.text().toLowerCase(Locale.ROOT);
                    double score = terms.stream().filter(normalized::contains).count();
                    offer(candidates, line, i, score / Math.sqrt(terms.size()));
                }
            } else {
                for (var document : documents) {
                    offer(candidates, document.chunk(), i, score(document, terms) / Math.sqrt(terms.size()));
                }
            }
        }
        var best = candidates.values().stream()
                .sorted(Comparator.comparingDouble((Candidate c) -> c.hit().score()).reversed()
                        .thenComparing(c -> c.hit().file()).thenComparing(c -> c.hit().text()))
                .limit(limit).toList();
        var selected = parts.size() <= 1 ? parts : best.stream().map(Candidate::part).distinct()
                .limit(2).sorted().map(parts::get).toList();
        return new Result(queries, selected, best.stream().map(Candidate::hit).toList());
    }

    private static void offer(Map<DocumentIndex.Chunk, Candidate> candidates,
                              DocumentIndex.Chunk chunk, int part, double score) {
        if (score > 0) {
            var next = new Candidate(part, new Hit(chunk.file(), chunk.text(), score));
            candidates.merge(chunk, next, (old, value) -> old.hit().score() >= score ? old : value);
        }
    }

    private double score(Indexed document, Set<String> terms) {
        double score = 0;
        for (String term : terms) {
            int count = document.counts().getOrDefault(term, 0);
            if (count == 0) {
                continue;
            }
            if (ranking == Ranking.SIMPLE) {
                score++;
            } else {
                double idf = Math.log1p((documents.size() - frequencies.get(term) + 0.5)
                        / (frequencies.get(term) + 0.5));
                score += idf * count * 2.2 / (count + 1.2 * (0.25 + 0.75 * document.length() / averageLength));
            }
        }
        return score;
    }

    private static List<String> literalWords(String text) {
        return WORD.matcher(text.toLowerCase(Locale.ROOT)).results()
                .map(match -> match.group()).filter(word -> word.length() > 1 && !STOP.contains(word)).toList();
    }

    private List<String> words(String text) {
        return literalWords(text.replace('ё', 'е').replace('Ё', 'Е')).stream()
                .map(word -> stemming && word.length() >= 5 ? SUFFIX.matcher(word).replaceFirst("") : word)
                .toList();
    }
}
