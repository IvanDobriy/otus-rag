package ru.otus.rag;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class Search {
    enum Ranking { SIMPLE, BM25, GREP, EMBEDDING, HYBRID, LATE_FUSION, FACT_FUSION, CASCADE;

        boolean hybrid() {
            return this == HYBRID || deferred();
        }

        boolean deferred() {
            return this == LATE_FUSION || factExpansion();
        }

        boolean factExpansion() {
            return this == FACT_FUSION || this == CASCADE;
        }

        boolean usesBm25() {
            return this == BM25 || hybrid();
        }
    }

    record Hit(String file, String text, double score) {}
    record Result(List<String> queries, List<String> questionParts, List<Hit> hits, List<SearchGraph.Node> graph,
                  List<List<Hit>> stepHits) {
        Result(List<String> queries, List<String> questionParts, List<Hit> hits, List<SearchGraph.Node> graph) {
            this(queries, questionParts, hits, graph,
                    graph.isEmpty() || graph.getFirst().type() == SearchGraph.Type.FUSION ? List.of() : List.of(hits));
        }

        Result(List<String> queries, List<String> questionParts, List<Hit> hits) {
            this(queries, questionParts, hits, List.of());
        }

        Result append(Result step, List<Hit> combined) {
            var allQueries = new ArrayList<>(queries);
            allQueries.addAll(step.queries());
            var nodes = new ArrayList<>(graph);
            for (var node : step.graph()) {
                nodes.add(nodes.isEmpty() ? node : node.after(nodes.size()));
            }
            var steps = new ArrayList<>(stepHits);
            steps.addAll(step.stepHits());
            return new Result(allQueries, questionParts, combined, nodes, List.copyOf(steps));
        }
    }
    record Terms(Map<String, Integer> counts, int length) {}
    private record Indexed(Passage passage, Terms terms) {}
    private record Passage(String file, String text) {}
    private record Candidate(int part, Hit hit) {}

    private static final Pattern QUESTION_SENTENCE = Pattern.compile("[^.!?\\r\\n]{5,500}\\?");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");
    private static final Pattern SUFFIX = Pattern.compile(
            "(иями|ями|ами|ого|ему|ому|ыми|ими|ая|яя|ое|ее|ые|ие|ий|ый|ой|ом|ям|ах|ях|ов|ев|ам|ем|ии|ия|ию|ей|[аеиоуыюяь])$");
    private static final Set<String> STOP = Set.of(
            "что", "это", "как", "или", "для", "где", "кто", "какой", "какая", "какие", "когда",
            "есть", "был", "была", "были", "его", "она", "они", "чем", "при", "над", "так", "из", "по",
            "же", "до", "на", "за", "от", "об", "под", "про", "который", "сколько");

    private final Map<String, String> titles = new HashMap<>();
    private final Map<Passage, Passage> csvSources = new HashMap<>();
    private final Ranking ranking;
    private final VectorIndex vectors;
    private final boolean stemming;
    private final double questionBoost;
    private final List<Indexed> documents;
    private final List<Passage> lines;
    private final Map<String, Integer> frequencies = new HashMap<>();
    private final double averageLength;

    Search(List<DocumentIndex.Chunk> chunks, Ranking ranking, boolean stemming, double questionBoost) {
        this(chunks, ranking, stemming, questionBoost, null, false);
    }

    Search(List<DocumentIndex.Chunk> chunks, Ranking ranking, boolean stemming,
           double questionBoost, VectorIndex vectors, boolean csvLabels) {
        this.ranking = ranking;
        this.vectors = vectors;
        this.stemming = stemming;
        this.questionBoost = questionBoost;
        if (ranking.factExpansion()) {
            for (var chunk : chunks) {
                if (chunk.text().startsWith("# ")) {
                    titles.putIfAbsent(chunk.file(), chunk.text().lines().findFirst().orElseThrow().substring(2));
                }
            }
        }
        documents = chunks.stream().map(chunk -> {
            var copy = ranking.usesBm25() && csvLabels ? chunk.cached().copy() : null;
            if (copy != null && vectors != null) {
                csvSources.put(new Passage(chunk.file(), chunk.text()), new Passage(chunk.file(), copy.sourceText()));
            }
            Terms terms = copy == null
                    ? (stemming ? chunk.cached().stemmed() : chunk.cached().exact())
                    : (stemming ? copy.stemmed() : copy.exact());
            terms.counts().keySet().forEach(word -> frequencies.merge(word, 1, Integer::sum));
            return new Indexed(new Passage(chunk.file(), copy == null ? chunk.text() : copy.sourceText()), terms);
        }).toList();
        lines = chunks.stream().flatMap(chunk -> chunk.text().lines()
                .map(line -> new Passage(chunk.file(), line))).distinct().toList();
        averageLength = Math.max(1, documents.stream().mapToInt(document -> document.terms().length()).average().orElse(1));
    }

    Result find(String question, int limit, boolean grep) {
        return find(question, limit, grep, "");
    }

    Result find(String question, int limit, boolean grep, String requiredText) {
        Set<String> requiredTerms = new LinkedHashSet<>(words(requiredText, stemming));
        List<String> parts = new ArrayList<>(DocumentIndex.split(question, 2500, 250));
        int windows = parts.size();
        if (windows > 1) {
            QUESTION_SENTENCE.matcher(question).results().map(match -> match.group().strip()).distinct()
                    .forEach(parts::add);
        }
        List<String> queries = new ArrayList<>();
        Map<Passage, Candidate> candidates = new HashMap<>();
        boolean literal = grep || ranking == Ranking.GREP;
        boolean semantic = !literal && ranking == Ranking.EMBEDDING;
        var vectorMatches = semantic ? vectors.find(parts, limit) : List.<List<Hit>>of();
        for (int i = 0; i < parts.size(); i++) {
            double weight = i >= windows ? questionBoost : 1.0;
            if (semantic) {
                queries.add(parts.get(i));
                for (Hit hit : vectorMatches.get(i)) {
                    offer(candidates, new Passage(hit.file(), hit.text()), i, hit.score() * weight);
                }
                continue;
            }
            Set<String> terms = new LinkedHashSet<>(literal ? literalWords(parts.get(i)) : words(parts.get(i), stemming));
            if (terms.isEmpty()) {
                continue;
            }
            queries.add(String.join(" ", terms));
            double normalization = Math.sqrt(terms.size());
            if (literal) {
                for (var line : lines) {
                    String normalized = line.text().toLowerCase(Locale.ROOT);
                    double score = terms.stream().filter(normalized::contains).count();
                    offer(candidates, line, i, score / normalization * weight);
                }
            } else {
                for (var document : documents) {
                    if (!document.terms().counts().keySet().containsAll(requiredTerms)) {
                        continue;
                    }
                    double score = score(document, terms) / normalization * weight;
                    if (score > 0) {
                        offer(candidates, document.passage(), i, score);
                    }
                }
            }
        }
        var best = candidates.values().stream()
                .sorted(Comparator.comparingDouble((Candidate c) -> c.hit().score()).reversed()
                        .thenComparing(c -> c.hit().file()).thenComparing(c -> c.hit().text()))
                .limit(limit).toList();
        var bestParts = best.stream().map(Candidate::part).distinct().toList();
        if (questionBoost > 1 && bestParts.stream().anyMatch(part -> part >= windows)) {
            bestParts = bestParts.stream().filter(part -> part >= windows).toList();
        }
        var selected = parts.size() <= 1 ? parts : bestParts.stream().limit(2).sorted().map(parts::get).toList();
        var hits = best.stream().map(Candidate::hit).toList();
        if (literal || !ranking.hybrid()) {
            return new Result(queries, selected, hits);
        }
        if (selected.isEmpty()) {
            selected = parts.subList(0, windows);
        }
        String query = String.join("\n", selected);
        if (ranking.deferred()) {
            var node = new SearchGraph.Node(1, null, query, SearchGraph.classify(query, requiredText),
                    false, hits.size(), 0, hits.size());
            return new Result(queries, selected, hits, List.of(node));
        }
        var matches = new LinkedHashSet<Passage>();
        for (var window : vectors.find(selected, limit)) {
            for (Hit hit : window) {
                var passage = new Passage(hit.file(), hit.text());
                var source = csvSources.getOrDefault(passage, passage);
                if (requiredTerms.isEmpty() || words(source.text(), stemming).containsAll(requiredTerms)) {
                    matches.add(source);
                }
            }
        }
        var routed = fuse(hits, matches, limit);
        var node = new SearchGraph.Node(1, null, query, SearchGraph.classify(query, requiredText),
                true, hits.size(), matches.size(), routed.size());
        return new Result(queries, selected, routed, List.of(node));
    }

    Result finish(Result result, int limit) {
        if (!ranking.deferred() || result.graph().isEmpty()) {
            return result;
        }
        if (ranking == Ranking.CASCADE && Cascade.confident(result, stemming)) {
            return result;
        }
        var inputs = new LinkedHashSet<>(result.questionParts());
        result.graph().stream().skip(1).map(SearchGraph.Node::query).forEach(inputs::add);
        if (result.graph().size() > 1 && !result.hits().isEmpty()) {
            if (ranking.factExpansion()) {
                String refined = FactQuery.refine(result, titles);
                if (!refined.isBlank()) {
                    inputs.add(refined);
                }
            } else {
                inputs.add(result.graph().getFirst().query() + "\n" + result.hits().getFirst().text());
            }
        }
        var batch = List.copyOf(inputs);
        var windows = vectors.find(batch, limit);
        var semantic = new LinkedHashSet<Passage>();
        // Interleave ranks so a single expanded query cannot occupy the entire vector list.
        for (int rank = 0; rank < limit && semantic.size() < limit; rank++) {
            for (var window : windows) {
                if (rank < window.size() && semantic.size() < limit) {
                    var hit = window.get(rank);
                    var raw = new Passage(hit.file(), hit.text());
                    semantic.add(csvSources.getOrDefault(raw, raw));
                }
            }
        }
        var hits = fuse(result.hits(), semantic, limit);
        var node = new SearchGraph.Node(1, null, String.join("\n", batch), SearchGraph.Type.FUSION,
                true, result.hits().size(), semantic.size(), hits.size());
        return result.append(new Result(batch, List.of(), hits, List.of(node)), hits);
    }

    private static List<Hit> fuse(List<Hit> lexical, Set<Passage> semantic, int limit) {
        // Stable sort preserves vector order when reciprocal scores tie.
        var scores = new LinkedHashMap<Passage, Double>();
        addRanks(scores, semantic);
        var passages = new LinkedHashSet<Passage>();
        for (var hit : lexical) {
            passages.add(new Passage(hit.file(), hit.text()));
        }
        addRanks(scores, passages);
        return scores.entrySet().stream()
                .sorted(Map.Entry.<Passage, Double>comparingByValue().reversed())
                .limit(limit)
                .map(entry -> new Hit(entry.getKey().file(), entry.getKey().text(), entry.getValue()))
                .toList();
    }

    private static void addRanks(Map<Passage, Double> scores, Set<Passage> passages) {
        int rank = 1;
        for (var passage : passages) {
            scores.merge(passage, 1.0 / (60 + rank), Double::sum);
            rank++;
        }
    }

    private static void offer(Map<Passage, Candidate> candidates,
                              Passage chunk, int part, double score) {
        if (score > 0) {
            var next = new Candidate(part, new Hit(chunk.file(), chunk.text(), score));
            candidates.merge(chunk, next, (old, value) -> old.hit().score() >= score ? old : value);
        }
    }

    private double score(Indexed document, Set<String> terms) {
        double score = 0;
        for (String term : terms) {
            int count = document.terms().counts().getOrDefault(term, 0);
            if (count == 0) {
                continue;
            }
            if (ranking == Ranking.SIMPLE) {
                score++;
            } else {
                double idf = Math.log1p((documents.size() - frequencies.get(term) + 0.5)
                        / (frequencies.get(term) + 0.5));
                score += idf * count * 2.2 / (count + 1.2 * (0.25 + 0.75 * document.terms().length() / averageLength));
            }
        }
        return score;
    }

    private static List<String> literalWords(String text) {
        return WORD.matcher(text.toLowerCase(Locale.ROOT)).results()
                .map(match -> match.group()).filter(word -> word.length() > 1 && !STOP.contains(word)).toList();
    }

    static Terms terms(String text, boolean stemming) {
        List<String> tokens = words(text, stemming);
        Map<String, Integer> counts = new HashMap<>();
        tokens.forEach(word -> counts.merge(word, 1, Integer::sum));
        return new Terms(counts, tokens.size());
    }

    private static List<String> words(String text, boolean stemming) {
        return literalWords(text.replace('ё', 'е').replace('Ё', 'Е')).stream()
                .map(word -> stemming && word.length() >= 5 ? SUFFIX.matcher(word).replaceFirst("") : word)
                .toList();
    }
}
