package com.lucene.search.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucene.search.model.SearchRequest;
import com.lucene.search.model.SearchResponse;
import com.lucene.search.service.SearchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Runs relevance evaluation using the query set and judgments.
 * Computes MRR (Mean Reciprocal Rank) and Hit@K metrics.
 * 
 * Enable with the Spring Boot application argument --eval.
 */
@Component
@Order(2)
public class EvaluationRunner implements CommandLineRunner {
    private static final Logger logger = LoggerFactory.getLogger(EvaluationRunner.class);

    private final SearchService searchService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public EvaluationRunner(SearchService searchService) {
        this.searchService = searchService;
    }

    @Override
    public void run(String... args) throws Exception {
        // Check if evaluation is requested via command line argument
        boolean runEval = Arrays.asList(args).contains("--eval") || Arrays.asList(args).contains("-e");
        
        if (!runEval) {
            return;
        }

        logger.info("Starting relevance evaluation...");
        long startTime = System.currentTimeMillis();

        // Load queries and judgments
        List<Query> queries = loadQueries();
        Map<String, Judgment> judgments = loadJudgments();

        if (queries.isEmpty() || judgments.isEmpty()) {
            throw new IllegalStateException(
                    "No queries or judgments loaded. Check eval/queries.json and eval/judgments.json");
        }

        logger.info("Loaded {} queries and {} judgments", queries.size(), judgments.size());

        // Run evaluation
        EvaluationResults results = evaluate(queries, judgments);
        int corpusSize = searchService.getIndexStats().getNumDocs();
        int relevantDocumentLabels = judgments.values().stream()
                .mapToInt(judgment -> judgment.getRelevantDocs().size())
                .sum();

        // Print results
        printResults(results, corpusSize, relevantDocumentLabels);

        long elapsed = System.currentTimeMillis() - startTime;
        logger.info("Evaluation completed in {}ms", elapsed);
    }

    public EvaluationResults evaluate(List<Query> queries, Map<String, Judgment> judgments) {
        validateEvaluationSet(queries, judgments);
        List<QueryResult> queryResults = new ArrayList<>();
        double totalRR = 0.0;
        int hitAt1 = 0;
        int hitAt5 = 0;
        int hitAt10 = 0;
        int evaluatedQueries = 0;

        for (Query query : queries) {
            Judgment judgment = judgments.get(query.getId());
            evaluatedQueries++;

            // Execute search
            SearchRequest request = new SearchRequest(query.getQuery(), 1, 10, null);
            SearchResponse response;
            try {
                response = searchService.search(request);
            } catch (Exception e) {
                throw new IllegalStateException("Search failed for evaluation query " + query.getId(), e);
            }

            // Calculate metrics for this query
            List<String> resultIds = response.getResults().stream()
                    .map(r -> r.getId())
                    .collect(Collectors.toList());

            Set<String> relevantSet = new HashSet<>(judgment.getRelevantDocs());
            
            double rr = 0.0;
            boolean hit1 = false, hit5 = false, hit10 = false;

            for (int i = 0; i < resultIds.size(); i++) {
                String docId = resultIds.get(i);
                int rank = i + 1;

                if (relevantSet.contains(docId)) {
                    if (rr == 0.0) {
                        rr = 1.0 / rank; // Reciprocal rank of first relevant result
                    }
                    if (rank <= 1) hit1 = true;
                    if (rank <= 5) hit5 = true;
                    if (rank <= 10) hit10 = true;
                }
            }

            totalRR += rr;
            if (hit1) hitAt1++;
            if (hit5) hitAt5++;
            if (hit10) hitAt10++;

            queryResults.add(new QueryResult(
                    query.getId(),
                    query.getQuery(),
                    resultIds.size(),
                    hit1 ? 1 : 0,
                    hit5 ? 1 : 0,
                    hit10 ? 1 : 0,
                    rr
            ));

            logger.debug("Query {}: RR={}, Hit@1={}, Hit@5={}, Hit@10={}, Results={}",
                    query.getId(), String.format(Locale.ROOT, "%.4f", rr),
                    hit1 ? 1 : 0, hit5 ? 1 : 0, hit10 ? 1 : 0, resultIds.size());
        }

        double mrr = evaluatedQueries > 0 ? totalRR / evaluatedQueries : 0.0;
        double hitAt1Rate = evaluatedQueries > 0 ? (double) hitAt1 / evaluatedQueries : 0.0;
        double hitAt5Rate = evaluatedQueries > 0 ? (double) hitAt5 / evaluatedQueries : 0.0;
        double hitAt10Rate = evaluatedQueries > 0 ? (double) hitAt10 / evaluatedQueries : 0.0;

        return new EvaluationResults(
                queries.size(),
                judgments.size(),
                evaluatedQueries,
                mrr,
                hitAt1Rate,
                hitAt5Rate,
                hitAt10Rate,
                queryResults
        );
    }

    private void validateEvaluationSet(List<Query> queries, Map<String, Judgment> judgments) {
        if (queries == null || queries.isEmpty() || judgments == null || judgments.isEmpty()) {
            throw new IllegalArgumentException("Evaluation queries and judgments must both be non-empty");
        }

        Set<String> queryIds = new HashSet<>();
        for (Query query : queries) {
            if (query == null || query.getId() == null || query.getId().isBlank()
                    || query.getQuery() == null || query.getQuery().isBlank()) {
                throw new IllegalArgumentException("Every evaluation query needs a non-empty ID and query");
            }
            if (!queryIds.add(query.getId())) {
                throw new IllegalArgumentException("Duplicate evaluation query ID: " + query.getId());
            }

            Judgment judgment = judgments.get(query.getId());
            if (judgment == null || judgment.getRelevantDocs() == null || judgment.getRelevantDocs().isEmpty()) {
                throw new IllegalArgumentException("Missing relevant-document judgments for query " + query.getId());
            }

            for (String documentId : judgment.getRelevantDocs()) {
                if (documentId == null || documentId.isBlank()) {
                    throw new IllegalArgumentException("Blank relevant document ID for query " + query.getId());
                }
                try {
                    if (searchService.getDocument(documentId).isEmpty()) {
                        throw new IllegalArgumentException("Judged document " + documentId
                                + " for query " + query.getId() + " is not present in the index");
                    }
                } catch (IOException e) {
                    throw new IllegalStateException("Unable to validate judged document " + documentId, e);
                }
            }
        }

        if (!queryIds.equals(judgments.keySet())) {
            Set<String> unexpectedIds = new HashSet<>(judgments.keySet());
            unexpectedIds.removeAll(queryIds);
            throw new IllegalArgumentException("Judgments contain unknown query IDs: " + unexpectedIds);
        }
    }

    private List<Query> loadQueries() throws IOException {
        File queriesFile = new File("eval/queries.json");
        if (!queriesFile.exists()) {
            // Try relative to project root
            queriesFile = new File("../eval/queries.json");
        }
        if (!queriesFile.exists()) {
            // Try from classpath
            try (var is = getClass().getClassLoader().getResourceAsStream("eval/queries.json")) {
                if (is != null) {
                    return objectMapper.readValue(is, QueriesWrapper.class).getQueries();
                }
            }
            logger.error("Queries file not found at: {}", queriesFile.getAbsolutePath());
            return Collections.emptyList();
        }
        return objectMapper.readValue(queriesFile, QueriesWrapper.class).getQueries();
    }

    private Map<String, Judgment> loadJudgments() throws IOException {
        File judgmentsFile = new File("eval/judgments.json");
        if (!judgmentsFile.exists()) {
            judgmentsFile = new File("../eval/judgments.json");
        }
        if (!judgmentsFile.exists()) {
            try (var is = getClass().getClassLoader().getResourceAsStream("eval/judgments.json")) {
                if (is != null) {
                    return objectMapper.readValue(is, JudgmentsWrapper.class).getJudgments().stream()
                            .collect(Collectors.toMap(Judgment::getQueryId, j -> j));
                }
            }
            logger.error("Judgments file not found at: {}", judgmentsFile.getAbsolutePath());
            return Collections.emptyMap();
        }
        return objectMapper.readValue(judgmentsFile, JudgmentsWrapper.class).getJudgments().stream()
                .collect(Collectors.toMap(Judgment::getQueryId, j -> j));
    }

    private void printResults(EvaluationResults results, int corpusSize, int relevantDocumentLabels) {
        long hitAt1Count = results.getQueryResults().stream().filter(result -> result.getHitAt1() == 1).count();
        long hitAt5Count = results.getQueryResults().stream().filter(result -> result.getHitAt5() == 1).count();
        long hitAt10Count = results.getQueryResults().stream().filter(result -> result.getHitAt10() == 1).count();
        System.out.println("\n==========================================");
        System.out.println("RELEVANCE EVALUATION RESULTS");
        System.out.println("==========================================");
        System.out.printf(Locale.ROOT,
                "Dataset: %d documents, %d queries, %d query judgments, %d relevant document IDs%n",
                corpusSize, results.getTotalQueries(), results.getTotalJudgments(), relevantDocumentLabels);
        System.out.printf(Locale.ROOT, "Evaluated: %d queries%n", results.getEvaluatedQueries());
        System.out.println("------------------------------------------");
        System.out.printf(Locale.ROOT, "MRR (Mean Reciprocal Rank):    %.4f%n", results.getMrr());
        System.out.printf(Locale.ROOT, "Hit@1:                         %.4f (%d/%d)%n",
                results.getHitAt1(), hitAt1Count, results.getEvaluatedQueries());
        System.out.printf(Locale.ROOT, "Hit@5:                         %.4f (%d/%d)%n",
                results.getHitAt5(), hitAt5Count, results.getEvaluatedQueries());
        System.out.printf(Locale.ROOT, "Hit@10:                        %.4f (%d/%d)%n",
                results.getHitAt10(), hitAt10Count, results.getEvaluatedQueries());
        System.out.println("------------------------------------------");
        System.out.println("Per-query details:");
        System.out.println("------------------------------------------");
        
        for (QueryResult qr : results.getQueryResults()) {
            System.out.printf(Locale.ROOT, "  %s: RR=%.4f Hit@1=%d Hit@5=%d Hit@10=%d Results=%d%n",
                    qr.getQueryId(), qr.getReciprocalRank(), qr.getHitAt1(),
                    qr.getHitAt5(), qr.getHitAt10(), qr.getResultCount());
        }
        System.out.println("==========================================\n");
    }

    // JSON wrapper classes
    public static class QueriesWrapper {
        private List<Query> queries;
        public List<Query> getQueries() { return queries; }
        public void setQueries(List<Query> queries) { this.queries = queries; }
    }

    public static class JudgmentsWrapper {
        private List<Judgment> judgments;
        public List<Judgment> getJudgments() { return judgments; }
        public void setJudgments(List<Judgment> judgments) { this.judgments = judgments; }
    }

    public static class Query {
        private String id;
        private String query;
        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getQuery() { return query; }
        public void setQuery(String query) { this.query = query; }
    }

    public static class Judgment {
        private String queryId;
        private List<String> relevantDocs;
        private String notes;
        public String getQueryId() { return queryId; }
        public void setQueryId(String queryId) { this.queryId = queryId; }
        public List<String> getRelevantDocs() { return relevantDocs; }
        public void setRelevantDocs(List<String> relevantDocs) { this.relevantDocs = relevantDocs; }
        public String getNotes() { return notes; }
        public void setNotes(String notes) { this.notes = notes; }
    }

    public static class QueryResult {
        private String queryId;
        private String query;
        private int resultCount;
        private int hitAt1;
        private int hitAt5;
        private int hitAt10;
        private double reciprocalRank;

        public QueryResult(String queryId, String query, int resultCount, int hitAt1,
                           int hitAt5, int hitAt10, double reciprocalRank) {
            this.queryId = queryId;
            this.query = query;
            this.resultCount = resultCount;
            this.hitAt1 = hitAt1;
            this.hitAt5 = hitAt5;
            this.hitAt10 = hitAt10;
            this.reciprocalRank = reciprocalRank;
        }

        public String getQueryId() { return queryId; }
        public String getQuery() { return query; }
        public int getResultCount() { return resultCount; }
        public int getHitAt1() { return hitAt1; }
        public int getHitAt5() { return hitAt5; }
        public int getHitAt10() { return hitAt10; }
        public double getReciprocalRank() { return reciprocalRank; }
    }

    public static class EvaluationResults {
        private int totalQueries;
        private int totalJudgments;
        private int evaluatedQueries;
        private double mrr;
        private double hitAt1;
        private double hitAt5;
        private double hitAt10;
        private List<QueryResult> queryResults;

        public EvaluationResults(int totalQueries, int totalJudgments, int evaluatedQueries,
                                 double mrr, double hitAt1, double hitAt5, double hitAt10,
                                 List<QueryResult> queryResults) {
            this.totalQueries = totalQueries;
            this.totalJudgments = totalJudgments;
            this.evaluatedQueries = evaluatedQueries;
            this.mrr = mrr;
            this.hitAt1 = hitAt1;
            this.hitAt5 = hitAt5;
            this.hitAt10 = hitAt10;
            this.queryResults = queryResults;
        }

        public int getTotalQueries() { return totalQueries; }
        public int getTotalJudgments() { return totalJudgments; }
        public int getEvaluatedQueries() { return evaluatedQueries; }
        public double getMrr() { return mrr; }
        public double getHitAt1() { return hitAt1; }
        public double getHitAt5() { return hitAt5; }
        public double getHitAt10() { return hitAt10; }
        public List<QueryResult> getQueryResults() { return queryResults; }
    }
}