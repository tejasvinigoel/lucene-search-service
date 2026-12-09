package com.lucene.search.config;

import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.search.similarities.BM25Similarity;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Lucene configuration for index directory, analyzer, and index writer.
 */
@Configuration
public class LuceneConfig {

    @Value("${lucene.index.path:./data/index}")
    private String indexPath;

    @Value("${lucene.index.create-if-missing:true}")
    private boolean createIfMissing;

    /**
     * Creates the Lucene index directory.
     * Uses FSDirectory for file-system based storage.
     */
    @Bean
    public Directory luceneDirectory() throws IOException {
        Path path = Path.of(indexPath);
        if (createIfMissing && !Files.exists(path)) {
            Files.createDirectories(path);
        }
        return FSDirectory.open(path);
    }

    /**
     * Creates the StandardAnalyzer for text processing.
     * This analyzer uses Unicode text segmentation, lowercasing, and stopword removal.
     */
    @Bean
    public StandardAnalyzer standardAnalyzer() {
        return new StandardAnalyzer();
    }

    /**
     * Creates the IndexWriterConfig with BM25 similarity for ranking.
     * BM25 is the default similarity in modern Lucene and provides good relevance ranking.
     */
    @Bean
    public IndexWriterConfig indexWriterConfig(StandardAnalyzer analyzer) {
        IndexWriterConfig config = new IndexWriterConfig(analyzer);
        config.setSimilarity(new BM25Similarity());
        // Open mode: CREATE_OR_APPEND - creates index if missing, otherwise opens existing
        config.setOpenMode(IndexWriterConfig.OpenMode.CREATE_OR_APPEND);
        // Use a reasonable RAM buffer for indexing performance
        config.setRAMBufferSizeMB(64.0);
        // Commit on close by default
        config.setCommitOnClose(true);
        return config;
    }

    /**
     * Creates the IndexWriter bean.
     * Note: This is a singleton bean - in production, consider using a pool or
     * managing writers per-thread for concurrent writes.
     */
    @Bean
    public IndexWriter indexWriter(Directory directory, IndexWriterConfig config) throws IOException {
        return new IndexWriter(directory, config);
    }
}