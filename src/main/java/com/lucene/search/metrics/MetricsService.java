package com.lucene.search.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Metrics service for tracking request counts, errors, and search latency.
 * Uses Micrometer for metrics collection and exposes custom aggregations.
 */
@Service
public class MetricsService {
    private static final Logger logger = LoggerFactory.getLogger(MetricsService.class);

    private final MeterRegistry meterRegistry;

    // Custom counters for request tracking
    private final ConcurrentHashMap<String, LongAdder> requestCounts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, LongAdder> errorCounts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Timer> latencyTimers = new ConcurrentHashMap<>();

    // Search latency tracking
    private final LongAdder searchCount = new LongAdder();
    private final LongAdder searchErrorCount = new LongAdder();
    private final Timer searchLatencyTimer;

    public MetricsService(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
        this.searchLatencyTimer = Timer.builder("search.latency")
                .description("Search request latency")
                .register(meterRegistry);
    }

    /**
     * Records a request with its outcome.
     */
    public void recordRequest(String endpoint, String method, int statusCode, long latencyMs) {
        String key = method + " " + endpoint;

        // Increment request counter
        requestCounts.computeIfAbsent(key, k -> new LongAdder()).increment();

        // Record in Micrometer
        Counter.builder("http.requests.total")
                .tag("endpoint", endpoint)
                .tag("method", method)
                .tag("status", String.valueOf(statusCode))
                .register(meterRegistry)
                .increment();

        // Track errors
        if (statusCode >= 400) {
            errorCounts.computeIfAbsent(key, k -> new LongAdder()).increment();
            Counter.builder("http.requests.errors")
                    .tag("endpoint", endpoint)
                    .tag("method", method)
                    .tag("status", String.valueOf(statusCode))
                    .register(meterRegistry)
                    .increment();
        }

        // Record latency
        Timer timer = latencyTimers.computeIfAbsent(key, k ->
                Timer.builder("http.request.latency")
                        .tag("endpoint", endpoint)
                        .tag("method", method)
                        .register(meterRegistry)
        );
        timer.record(latencyMs, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    /**
     * Records search latency separately for detailed tracking.
     */
    public void recordSearchLatency(long latencyMs) {
        searchCount.increment();
        searchLatencyTimer.record(latencyMs, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    /**
     * Records a search error.
     */
    public void recordSearchError() {
        searchErrorCount.increment();
    }

    /**
     * Gets aggregated metrics snapshot.
     */
    public MetricsSnapshot getMetrics() {
        return new MetricsSnapshot(
                requestCounts.entrySet().stream()
                        .collect(java.util.stream.Collectors.toMap(
                                Map.Entry::getKey,
                                e -> e.getValue().longValue()
                        )),
                errorCounts.entrySet().stream()
                        .collect(java.util.stream.Collectors.toMap(
                                Map.Entry::getKey,
                                e -> e.getValue().longValue()
                        )),
                latencyTimers.entrySet().stream()
                        .collect(java.util.stream.Collectors.toMap(
                                Map.Entry::getKey,
                                e -> new LatencySnapshot(
                                        e.getValue().count(),
                                        e.getValue().totalTime(java.util.concurrent.TimeUnit.MILLISECONDS),
                                        e.getValue().max(java.util.concurrent.TimeUnit.MILLISECONDS)
                                )
                        )),
                searchCount.longValue(),
                searchErrorCount.longValue(),
                new LatencySnapshot(
                        searchLatencyTimer.count(),
                        searchLatencyTimer.totalTime(java.util.concurrent.TimeUnit.MILLISECONDS),
                        searchLatencyTimer.max(java.util.concurrent.TimeUnit.MILLISECONDS)
                ),
                Instant.now()
        );
    }

    /**
     * Metrics snapshot for JSON serialization.
     */
    public static class MetricsSnapshot {
        private final java.util.Map<String, Long> requestCounts;
        private final java.util.Map<String, Long> errorCounts;
        private final java.util.Map<String, LatencySnapshot> latencyStats;
        private final long totalSearches;
        private final long totalSearchErrors;
        private final LatencySnapshot searchLatency;
        private final Instant timestamp;

        public MetricsSnapshot(java.util.Map<String, Long> requestCounts,
                                java.util.Map<String, Long> errorCounts,
                                java.util.Map<String, LatencySnapshot> latencyStats,
                                long totalSearches,
                                long totalSearchErrors,
                                LatencySnapshot searchLatency,
                                Instant timestamp) {
            this.requestCounts = requestCounts;
            this.errorCounts = errorCounts;
            this.latencyStats = latencyStats;
            this.totalSearches = totalSearches;
            this.totalSearchErrors = totalSearchErrors;
            this.searchLatency = searchLatency;
            this.timestamp = timestamp;
        }

        public java.util.Map<String, Long> getRequestCounts() { return requestCounts; }
        public java.util.Map<String, Long> getErrorCounts() { return errorCounts; }
        public java.util.Map<String, LatencySnapshot> getLatencyStats() { return latencyStats; }
        public long getTotalSearches() { return totalSearches; }
        public long getTotalSearchErrors() { return totalSearchErrors; }
        public LatencySnapshot getSearchLatency() { return searchLatency; }
        public Instant getTimestamp() { return timestamp; }
    }

    /**
     * Latency statistics snapshot.
     */
    public static class LatencySnapshot {
        private final long count;
        private final double totalMs;
        private final double maxMs;

        public LatencySnapshot(long count, double totalMs, double maxMs) {
            this.count = count;
            this.totalMs = totalMs;
            this.maxMs = maxMs;
        }

        public long getCount() { return count; }
        public double getTotalMs() { return totalMs; }
        public double getMaxMs() { return maxMs; }
        public double getAvgMs() { return count > 0 ? totalMs / count : 0; }
    }
}