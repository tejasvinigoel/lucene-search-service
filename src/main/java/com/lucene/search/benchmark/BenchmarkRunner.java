package com.lucene.search.benchmark;

import com.lucene.search.model.SearchRequest;
import com.lucene.search.model.SearchResponse;
import com.lucene.search.service.SearchService;
import com.lucene.search.service.TestDataGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * Runs performance benchmarks for search latency and throughput.
 * 
 * Run with: java -cp target/lucene-search-service-1.0.0.jar com.lucene.search.benchmark.BenchmarkRunner
 * Or as a Spring Boot command line runner with --benchmark flag
 */
@Component
@Order(3)
public class BenchmarkRunner implements CommandLineRunner {
    private static final Logger logger = LoggerFactory.getLogger(BenchmarkRunner.class);

    private final SearchService searchService;
    private final TestDataGenerator testDataGenerator;

    // Benchmark queries - representative search patterns
    private static final String[] BENCHMARK_QUERIES = {
        "lucene indexing performance",
        "bm25 similarity ranking",
        "full text search tutorial",
        "inverted index data structure",
        "query parser syntax",
        "analyzer tokenization stemming",
        "search relevance evaluation",
        "document scoring explained",
        "faceted search implementation",
        "indexwriter commit performance",
        "lucene vs elasticsearch",
        "near real time search",
        "memory index performance",
        "custom similarity lucene",
        "highlighting search results",
        "phrase query slop factor",
        "fuzzy search edit distance",
        "wildcard query performance",
        "boolean query optimization",
        "sort by field value"
    };

    @Autowired
    public BenchmarkRunner(SearchService searchService, TestDataGenerator testDataGenerator) {
        this.searchService = searchService;
        this.testDataGenerator = testDataGenerator;
    }

    @Override
    public void run(String... args) throws Exception {
        boolean runBenchmark = Arrays.asList(args).contains("--benchmark") || Arrays.asList(args).contains("-b");
        
        if (!runBenchmark) {
            return;
        }

        logger.info("Starting performance benchmark...");
        long startTime = System.currentTimeMillis();

        // Parse arguments
        int numThreads = parseArg(args, "--threads", "-t", 4);
        int durationSeconds = parseArg(args, "--duration", "-d", 30);
        int warmupSeconds = parseArg(args, "--warmup", "-w", 5);
        int corpusSize = parseArg(args, "--corpus", "-c", 5000);

        // Build index with benchmark corpus if needed
        logger.info("Building benchmark corpus of {} documents...", corpusSize);
        buildBenchmarkIndex(corpusSize);

        // Warmup
        logger.info("Warming up for {} seconds...", warmupSeconds);
        runBenchmarkPhase(warmupSeconds, numThreads, true);

        // Actual benchmark
        logger.info("Running benchmark for {} seconds with {} threads...", durationSeconds, numThreads);
        BenchmarkResults results = runBenchmarkPhase(durationSeconds, numThreads, false);

        // Print results
        printResults(results, corpusSize, numThreads, durationSeconds);

        long elapsed = System.currentTimeMillis() - startTime;
        logger.info("Benchmark completed in {}ms", elapsed);
    }

    private void buildBenchmarkIndex(int corpusSize) throws Exception {
        List<com.lucene.search.model.Document> corpus = testDataGenerator.generateCorpus(corpusSize);
        
        long indexStart = System.currentTimeMillis();
        int success = 0;
        for (com.lucene.search.model.Document doc : corpus) {
            try {
                searchService.upsertDocument(doc);
                success++;
            } catch (Exception e) {
                logger.warn("Failed to index {}: {}", doc.getId(), e.getMessage());
            }
        }
        long indexTime = System.currentTimeMillis() - indexStart;
        logger.info("Indexed {} documents in {}ms ({:.1f} docs/sec)", 
                success, indexTime, success / (indexTime / 1000.0));
    }

    private BenchmarkResults runBenchmarkPhase(int durationSeconds, int numThreads, boolean isWarmup) {
        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        AtomicLong totalRequests = new AtomicLong(0);
        AtomicLong totalErrors = new AtomicLong(0);
        List<Long> latencies = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch latch = new CountDownLatch(numThreads);

        long endTime = System.currentTimeMillis() + (durationSeconds * 1000L);

        for (int i = 0; i < numThreads; i++) {
            executor.submit(() -> {
                Random rand = new Random();
                try {
                    while (System.currentTimeMillis() < endTime) {
                        String query = BENCHMARK_QUERIES[rand.nextInt(BENCHMARK_QUERIES.length)];
                        SearchRequest request = new SearchRequest(query, 1, 10, null);
                        
                        long reqStart = System.currentTimeMillis();
                        try {
                            SearchResponse response = searchService.search(request);
                            long latency = System.currentTimeMillis() - reqStart;
                            latencies.add(latency);
                            totalRequests.incrementAndGet();
                        } catch (Exception e) {
                            totalErrors.incrementAndGet();
                            long latency = System.currentTimeMillis() - reqStart;
                            latencies.add(latency);
                        }
                        
                        // Small delay to prevent overwhelming
                        Thread.sleep(1);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    latch.countDown();
                }
            });
        }

        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            executor.shutdown();
            try {
                executor.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                executor.shutdownNow();
            }
        }

        if (isWarmup) {
            return null;
        }

        return calculateResults(latencies, totalRequests.get(), totalErrors.get(), durationSeconds);
    }

    private BenchmarkResults calculateResults(List<Long> latencies, long totalRequests, long totalErrors, int durationSeconds) {
        if (latencies.isEmpty()) {
            return new BenchmarkResults(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        }

        List<Long> sorted = latencies.stream().sorted().collect(Collectors.toList());
        int count = sorted.size();

        double p50 = percentile(sorted, 50);
        double p90 = percentile(sorted, 90);
        double p95 = percentile(sorted, 95);
        double p99 = percentile(sorted, 99);
        double avg = sorted.stream().mapToLong(Long::longValue).average().orElse(0);
        double max = sorted.get(count - 1);
        double min = sorted.get(0);

        double throughput = totalRequests / (double) durationSeconds;
        double errorRate = totalRequests > 0 ? (double) totalErrors / totalRequests : 0;

        return new BenchmarkResults(
                totalRequests, totalErrors, errorRate, throughput,
                min, max, avg, p50, p90, p95, p99
        );
    }

    private double percentile(List<Long> sorted, double p) {
        if (sorted.isEmpty()) return 0;
        int index = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
        index = Math.max(0, Math.min(index, sorted.size() - 1));
        return sorted.get(index);
    }

    private int parseArg(String[] args, String longName, String shortName, int defaultValue) {
        List<String> argList = Arrays.asList(args);
        int longIdx = argList.indexOf(longName);
        int shortIdx = argList.indexOf(shortName);
        
        int idx = (longIdx >= 0) ? longIdx : shortIdx;
        if (idx >= 0 && idx + 1 < args.length) {
            try {
                return Integer.parseInt(args[idx + 1]);
            } catch (NumberFormatException e) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    private void printResults(BenchmarkResults results, int corpusSize, int numThreads, int durationSeconds) {
        System.out.println("\n==========================================");
        System.out.println("PERFORMANCE BENCHMARK RESULTS");
        System.out.println("==========================================");
        System.out.printf("Configuration:%n");
        System.out.printf("  Corpus size:     %d documents%n", corpusSize);
        System.out.printf("  Threads:         %d%n", numThreads);
        System.out.printf("  Duration:        %d seconds%n", durationSeconds);
        System.out.printf("  Queries:         %d unique queries%n", BENCHMARK_QUERIES.length);
        System.out.println("------------------------------------------");
        System.out.printf("Results:%n");
        System.out.printf("  Total requests:  %d%n", results.getTotalRequests());
        System.out.printf("  Total errors:    %d (%.2f%%)%n", results.getTotalErrors(), results.getErrorRate() * 100);
        System.out.printf("  Throughput:      %.2f req/sec%n", results.getThroughput());
        System.out.println("------------------------------------------");
        System.out.printf("Latency (ms):%n");
        System.out.printf("  Min:             %.2f%n", results.getMin());
        System.out.printf("  Avg:             %.2f%n", results.getAvg());
        System.out.printf("  P50:             %.2f%n", results.getP50());
        System.out.printf("  P90:             %.2f%n", results.getP90());
        System.out.printf("  P95:             %.2f%n", results.getP95());
        System.out.printf("  P99:             %.2f%n", results.getP99());
        System.out.printf("  Max:             %.2f%n", results.getMax());
        System.out.println("==========================================\n");
    }

    public static class BenchmarkResults {
        private final long totalRequests;
        private final long totalErrors;
        private final double errorRate;
        private final double throughput;
        private final double min;
        private final double max;
        private final double avg;
        private final double p50;
        private final double p90;
        private final double p95;
        private final double p99;

        public BenchmarkResults(long totalRequests, long totalErrors, double errorRate, double throughput,
                                double min, double max, double avg, double p50, double p90, double p95, double p99) {
            this.totalRequests = totalRequests;
            this.totalErrors = totalErrors;
            this.errorRate = errorRate;
            this.throughput = throughput;
            this.min = min;
            this.max = max;
            this.avg = avg;
            this.p50 = p50;
            this.p90 = p90;
            this.p95 = p95;
            this.p99 = p99;
        }

        public long getTotalRequests() { return totalRequests; }
        public long getTotalErrors() { return totalErrors; }
        public double getErrorRate() { return errorRate; }
        public double getThroughput() { return throughput; }
        public double getMin() { return min; }
        public double getMax() { return max; }
        public double getAvg() { return avg; }
        public double getP50() { return p50; }
        public double getP90() { return p90; }
        public double getP95() { return p95; }
        public double getP99() { return p99; }
    }
}