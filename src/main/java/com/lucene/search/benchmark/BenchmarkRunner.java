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
 * Enable with the Spring Boot application argument --benchmark.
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
        int numThreads = parseArg(args, "--threads", "-t", 4, 1);
        int durationSeconds = parseArg(args, "--duration", "-d", 30, 1);
        int warmupSeconds = parseArg(args, "--warmup", "-w", 5, 0);
        int corpusSize = parseArg(args, "--corpus", "-c", 5000, 1);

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
        
        long indexStart = System.nanoTime();
        int success = 0;
        for (com.lucene.search.model.Document doc : corpus) {
            searchService.upsertDocument(doc);
            success++;
        }
        double indexTimeSeconds = (System.nanoTime() - indexStart) / 1_000_000_000.0;
        System.out.printf(Locale.ROOT, "Indexing: %d documents in %.3f seconds (%.1f docs/sec)%n",
                success, indexTimeSeconds, success / indexTimeSeconds);
    }

    private BenchmarkResults runBenchmarkPhase(int durationSeconds, int numThreads, boolean isWarmup)
            throws InterruptedException {
        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        AtomicLong totalRequests = new AtomicLong(0);
        AtomicLong totalErrors = new AtomicLong(0);
        List<Long> latencies = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch ready = new CountDownLatch(numThreads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch latch = new CountDownLatch(numThreads);
        AtomicLong benchmarkEndNanos = new AtomicLong();

        for (int i = 0; i < numThreads; i++) {
            final int workerId = i;
            executor.submit(() -> {
                Random rand = new Random(42L + workerId);
                try {
                    ready.countDown();
                    start.await();
                    while (!Thread.currentThread().isInterrupted()
                            && System.nanoTime() < benchmarkEndNanos.get()) {
                        String query = BENCHMARK_QUERIES[rand.nextInt(BENCHMARK_QUERIES.length)];
                        SearchRequest request = new SearchRequest(query, 1, 10, null);

                        long requestStart = System.nanoTime();
                        try {
                            SearchResponse response = searchService.search(request);
                            if (response == null) {
                                throw new IllegalStateException("Search returned a null response");
                            }
                        } catch (Exception e) {
                            totalErrors.incrementAndGet();
                            logger.debug("Benchmark search failed: {}", e.getMessage());
                        } finally {
                            latencies.add(System.nanoTime() - requestStart);
                            totalRequests.incrementAndGet();
                        }
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    latch.countDown();
                }
            });
        }

        long benchmarkStartNanos;
        try {
            ready.await();
            benchmarkStartNanos = System.nanoTime();
            benchmarkEndNanos.set(benchmarkStartNanos + TimeUnit.SECONDS.toNanos(durationSeconds));
            start.countDown();
            latch.await();
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
            throw e;
        } finally {
            executor.shutdown();
        }

        if (isWarmup) {
            return null;
        }

        double elapsedSeconds = (System.nanoTime() - benchmarkStartNanos) / 1_000_000_000.0;
        return calculateResults(latencies, totalRequests.get(), totalErrors.get(), elapsedSeconds);
    }

    static BenchmarkResults calculateResults(List<Long> latenciesNanos, long totalRequests,
                                             long totalErrors, double elapsedSeconds) {
        if (latenciesNanos.isEmpty()) {
            return new BenchmarkResults(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        }

        List<Long> sorted = latenciesNanos.stream().sorted().collect(Collectors.toList());
        int count = sorted.size();

        double p50 = percentile(sorted, 50) / 1_000_000.0;
        double p90 = percentile(sorted, 90) / 1_000_000.0;
        double p95 = percentile(sorted, 95) / 1_000_000.0;
        double p99 = percentile(sorted, 99) / 1_000_000.0;
        double avg = sorted.stream().mapToLong(Long::longValue).average().orElse(0) / 1_000_000.0;
        double max = sorted.get(count - 1) / 1_000_000.0;
        double min = sorted.get(0) / 1_000_000.0;

        double throughput = elapsedSeconds > 0 ? totalRequests / elapsedSeconds : 0;
        double errorRate = totalRequests > 0 ? (double) totalErrors / totalRequests : 0;

        return new BenchmarkResults(
                totalRequests, totalErrors, errorRate, throughput,
                min, max, avg, p50, p90, p95, p99
        );
    }

    private static double percentile(List<Long> sorted, double p) {
        if (sorted.isEmpty()) return 0;
        int index = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
        index = Math.max(0, Math.min(index, sorted.size() - 1));
        return sorted.get(index);
    }

    static int parseArg(String[] args, String longName, String shortName, int defaultValue, int minimum) {
        for (int i = 0; i < args.length; i++) {
            String argument = args[i];
            String value = null;
            if (argument.equals(longName) || argument.equals(shortName)) {
                if (i + 1 >= args.length) {
                    throw new IllegalArgumentException("Missing value for " + argument);
                }
                value = args[++i];
            } else if (argument.startsWith(longName + "=")) {
                value = argument.substring(longName.length() + 1);
            }

            if (value != null) {
                try {
                    int parsed = Integer.parseInt(value);
                    if (parsed < minimum) {
                        throw new IllegalArgumentException(longName + " must be at least " + minimum);
                    }
                    return parsed;
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Invalid integer for " + longName + ": " + value, e);
                }
            }
        }
        return defaultValue;
    }

    private void printResults(BenchmarkResults results, int corpusSize, int numThreads, int durationSeconds) {
        System.out.println("\n==========================================");
        System.out.println("PERFORMANCE BENCHMARK RESULTS");
        System.out.println("==========================================");
        System.out.printf(Locale.ROOT, "Configuration:%n");
        System.out.printf(Locale.ROOT, "  Corpus size:     %d documents%n", corpusSize);
        System.out.printf(Locale.ROOT, "  Threads:         %d%n", numThreads);
        System.out.printf(Locale.ROOT, "  Duration:        %d seconds%n", durationSeconds);
        System.out.printf(Locale.ROOT, "  Queries:         %d unique queries%n", BENCHMARK_QUERIES.length);
        System.out.printf(Locale.ROOT, "  Measurement:     direct in-process SearchService calls%n");
        System.out.printf(Locale.ROOT, "  Runtime:         Java %s, %s %s, %d processors%n",
                System.getProperty("java.version"), System.getProperty("os.name"),
                System.getProperty("os.arch"), Runtime.getRuntime().availableProcessors());
        System.out.println("------------------------------------------");
        System.out.printf(Locale.ROOT, "Results:%n");
        System.out.printf(Locale.ROOT, "  Total requests:  %d%n", results.getTotalRequests());
        System.out.printf(Locale.ROOT, "  Total errors:    %d (%.2f%%)%n",
                results.getTotalErrors(), results.getErrorRate() * 100);
        System.out.printf(Locale.ROOT, "  Throughput:      %.2f req/sec%n", results.getThroughput());
        System.out.println("------------------------------------------");
        System.out.printf(Locale.ROOT, "Latency (ms):%n");
        System.out.printf(Locale.ROOT, "  Min:             %.2f%n", results.getMin());
        System.out.printf(Locale.ROOT, "  Avg:             %.2f%n", results.getAvg());
        System.out.printf(Locale.ROOT, "  P50:             %.2f%n", results.getP50());
        System.out.printf(Locale.ROOT, "  P90:             %.2f%n", results.getP90());
        System.out.printf(Locale.ROOT, "  P95:             %.2f%n", results.getP95());
        System.out.printf(Locale.ROOT, "  P99:             %.2f%n", results.getP99());
        System.out.printf(Locale.ROOT, "  Max:             %.2f%n", results.getMax());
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