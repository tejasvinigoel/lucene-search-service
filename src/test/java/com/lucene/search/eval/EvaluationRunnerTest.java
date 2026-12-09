package com.lucene.search.eval;

import com.lucene.search.model.Document;
import com.lucene.search.service.SearchService;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.search.similarities.BM25Similarity;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EvaluationRunnerTest {

    @TempDir
    Path tempDir;

    private Directory directory;
    private StandardAnalyzer analyzer;
    private SearchService searchService;
    private EvaluationRunner runner;

    @BeforeEach
    void setUp() throws IOException {
        directory = FSDirectory.open(tempDir);
        analyzer = new StandardAnalyzer();
        IndexWriterConfig writerConfig = new IndexWriterConfig(analyzer);
        writerConfig.setSimilarity(new BM25Similarity());
        searchService = new SearchService(directory, analyzer, new IndexWriter(directory, writerConfig));
        searchService.init();
        runner = new EvaluationRunner(searchService);
    }

    @AfterEach
    void tearDown() throws Exception {
        searchService.shutdown();
        analyzer.close();
        directory.close();
    }

    @Test
    void computesReciprocalRankAndHitRatesFromJudgedDocuments() throws Exception {
        searchService.upsertDocument(new Document(
                "relevant", "Lucene relevance", "The search engine document is relevant.", List.of()));

        var results = runner.evaluate(
                List.of(query("q1", "lucene relevance")),
                Map.of("q1", judgment("q1", List.of("relevant"))));

        assertThat(results.getEvaluatedQueries()).isEqualTo(1);
        assertThat(results.getMrr()).isEqualTo(1.0);
        assertThat(results.getHitAt1()).isEqualTo(1.0);
        assertThat(results.getHitAt5()).isEqualTo(1.0);
        assertThat(results.getHitAt10()).isEqualTo(1.0);
    }

    @Test
    void rejectsJudgmentsReferencingDocumentsMissingFromIndex() throws Exception {
        assertThatThrownBy(() -> runner.evaluate(
                List.of(query("q1", "sample query")),
                Map.of("q1", judgment("q1", List.of("missing")))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not present in the index");
    }

    private EvaluationRunner.Query query(String id, String queryText) {
        var query = new EvaluationRunner.Query();
        query.setId(id);
        query.setQuery(queryText);
        return query;
    }

    private EvaluationRunner.Judgment judgment(String queryId, List<String> relevantDocs) {
        var judgment = new EvaluationRunner.Judgment();
        judgment.setQueryId(queryId);
        judgment.setRelevantDocs(relevantDocs);
        return judgment;
    }

}
