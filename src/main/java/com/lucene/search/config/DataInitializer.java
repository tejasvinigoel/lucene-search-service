package com.lucene.search.config;

import com.lucene.search.model.Document;
import com.lucene.search.service.SearchService;
import com.lucene.search.service.TestDataGenerator;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Initializes the index with test data on startup.
 * Runs after the application context is fully initialized.
 */
@Component
@Order(1)
public class DataInitializer implements CommandLineRunner {
    private static final Logger logger = LoggerFactory.getLogger(DataInitializer.class);

    private final SearchService searchService;
    private final TestDataGenerator testDataGenerator;

    @Value("${lucene.index.auto-populate:true}")
    private boolean autoPopulate;

    @Value("${lucene.index.eval-corpus-size:200}")
    private int evalCorpusSize;

    public DataInitializer(SearchService searchService, TestDataGenerator testDataGenerator) {
        this.searchService = searchService;
        this.testDataGenerator = testDataGenerator;
    }

    @Override
    public void run(String... args) throws Exception {
        if (!autoPopulate) {
            logger.info("Auto-populate disabled, skipping initial data load");
            return;
        }

        logger.info("Initializing index with evaluation corpus ({} documents)...", evalCorpusSize);
        long startTime = System.currentTimeMillis();

        List<Document> corpus = testDataGenerator.getEvaluationCorpus();
        // Limit to configured size
        if (corpus.size() > evalCorpusSize) {
            corpus = corpus.subList(0, evalCorpusSize);
        }

        int indexed = 0;
        int failed = 0;

        for (Document doc : corpus) {
            try {
                searchService.upsertDocument(doc);
                indexed++;
            } catch (Exception e) {
                logger.warn("Failed to index document {}: {}", doc.getId(), e.getMessage());
                failed++;
            }
        }

        long elapsed = System.currentTimeMillis() - startTime;
        logger.info("Index initialization complete: {} indexed, {} failed in {}ms",
                indexed, failed, elapsed);
    }
}