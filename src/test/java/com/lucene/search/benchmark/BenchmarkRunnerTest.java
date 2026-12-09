package com.lucene.search.benchmark;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BenchmarkRunnerTest {

    @Test
    void parsesEqualsStyleBenchmarkOptions() {
        assertThat(BenchmarkRunner.parseArg(new String[]{"--threads=8"}, "--threads", "-t", 4, 1))
                .isEqualTo(8);
    }

    @Test
    void parsesSeparateBenchmarkOptions() {
        assertThat(BenchmarkRunner.parseArg(new String[]{"-t", "6"}, "--threads", "-t", 4, 1))
                .isEqualTo(6);
    }

    @Test
    void rejectsNonPositiveBenchmarkOptions() {
        assertThatThrownBy(() -> BenchmarkRunner.parseArg(
                new String[]{"--threads=0"}, "--threads", "-t", 4, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 1");
    }

    @Test
    void calculatesLatencyInMillisecondsAndIncludesErrorsInRequestRate() {
        var results = BenchmarkRunner.calculateResults(
                List.of(1_000_000L, 2_000_000L, 3_000_000L, 4_000_000L),
                4,
                1,
                2.0);

        assertThat(results.getP50()).isEqualTo(2.0);
        assertThat(results.getP95()).isEqualTo(4.0);
        assertThat(results.getThroughput()).isEqualTo(2.0);
        assertThat(results.getErrorRate()).isEqualTo(0.25);
    }
}
