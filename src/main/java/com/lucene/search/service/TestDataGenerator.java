package com.lucene.search.service;

import com.lucene.search.model.Document;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Generates test documents for evaluation and benchmarking.
 * Uses a fixed seed for reproducible results.
 */
@Component
public class TestDataGenerator {
    private static final long SEED = 42L;
    private static final ThreadLocalRandom RANDOM = ThreadLocalRandom.current();

    // Technical topics for document generation
    private static final String[] TOPICS = {
        "lucene", "elasticsearch", "solr", "search", "indexing", "ranking",
        "bm25", "tf-idf", "vector search", "hybrid search", "analyzer",
        "tokenizer", "stemming", "stopwords", "synonyms", "query parser",
        "inverted index", "postings", "segments", "merge policy", "codec",
        "highlighting", "faceting", "spatial search", "join query", "payload",
        "near real time", "memory index", "directory", "fsdirectory", "mmap",
        "custom similarity", "phrase query", "fuzzy query", "wildcard query",
        "boolean query", "sort", "collation", "index sorting", "early termination",
        "knn", "hnsw", "vector index", "embeddings", "semantic search",
        "query rewrite", "query cache", "searcher manager", "index reader",
        "index writer", "thread safety", "concurrency", "backup restore",
        "document security", "field level security", "compression", "performance"
    };

    private static final String[] TAGS = {
        "lucene", "elasticsearch", "solr", "search-engine", "indexing",
        "ranking", "bm25", "vector-search", "analyzers", "query-parser",
        "performance", "tutorial", "architecture", "optimization", "api"
    };

    private static final String[] TITLE_TEMPLATES = {
        "Understanding %s in Apache Lucene",
        "Deep Dive: %s Implementation",
        "Best Practices for %s",
        "%s: A Comprehensive Guide",
        "Optimizing %s for Production",
        "Introduction to %s",
        "Advanced %s Techniques",
        "%s vs %s: Comparison",
        "Troubleshooting %s Issues",
        "%s Configuration Reference"
    };

    private static final String[] BODY_TEMPLATES = {
        "This document covers %s in detail. %s is a fundamental concept in search engines. " +
        "When working with %s, it's important to understand the underlying data structures. " +
        "The %s implementation in Lucene provides efficient storage and retrieval. " +
        "Key considerations include performance tuning, memory management, and proper configuration.",

        "In this guide, we explore %s and its role in modern search applications. " +
        "The %s module handles core functionality including indexing and querying. " +
        "Developers should be aware of common patterns and anti-patterns when using %s. " +
        "Performance benchmarks show significant improvements with proper %s configuration.",

        "A technical overview of %s in the context of Apache Lucene. " +
        "The %s component is responsible for critical search operations. " +
        "Understanding %s internals helps with debugging and optimization. " +
        "This includes segment management, merge policies, and cache strategies.",

        "Practical examples of %s usage in production systems. " +
        "When implementing %s, consider the trade-offs between accuracy and speed. " +
        "The %s API provides flexibility for custom extensions. " +
        "Real-world deployments demonstrate the scalability of %s solutions.",

        "Architecture deep-dive into %s components and their interactions. " +
        "The %s subsystem coordinates with other Lucene modules. " +
        "Key design decisions around %s affect overall search quality. " +
        "Monitoring and observability for %s are essential for production reliability."
    };

    /**
     * Generates a corpus of test documents with a fixed seed for reproducibility.
     */
    public static List<Document> generateCorpus(int count) {
        List<Document> documents = new ArrayList<>(count);
        
        // Use a local Random with fixed seed for reproducible generation
        Random rand = new Random(SEED);

        for (int i = 0; i < count; i++) {
            // Select topics for this document (1-3 topics)
            int numTopics = rand.nextInt(3) + 1;
            Set<String> docTopics = new LinkedHashSet<>();
            for (int j = 0; j < numTopics; j++) {
                docTopics.add(TOPICS[rand.nextInt(TOPICS.length)]);
            }
            List<String> topicList = new ArrayList<>(docTopics);

            // Generate title
            String primaryTopic = topicList.get(0);
            String titleTemplate = TITLE_TEMPLATES[rand.nextInt(TITLE_TEMPLATES.length)];
            String title;
            if (titleTemplate.contains("%s") && titleTemplate.indexOf("%s") != titleTemplate.lastIndexOf("%s")) {
                // Template with two placeholders
                String secondaryTopic = topicList.size() > 1 ? topicList.get(1) : TOPICS[rand.nextInt(TOPICS.length)];
                title = String.format(titleTemplate, primaryTopic, secondaryTopic);
            } else {
                title = String.format(titleTemplate, primaryTopic);
            }

            // Generate body
            String bodyTemplate = BODY_TEMPLATES[rand.nextInt(BODY_TEMPLATES.length)];
            int placeholderCount = countPlaceholders(bodyTemplate);
            String[] args = new String[placeholderCount];
            for (int k = 0; k < placeholderCount; k++) {
                args[k] = topicList.get(k % topicList.size());
            }
            String body = String.format(bodyTemplate, (Object[]) args);

            // Generate tags (1-4 tags)
            int numTags = rand.nextInt(4) + 1;
            Set<String> docTags = new LinkedHashSet<>();
            // Always include primary topic as tag
            docTags.add(primaryTopic.replace(" ", "-").toLowerCase());
            for (int j = 1; j < numTags; j++) {
                docTags.add(TAGS[rand.nextInt(TAGS.length)]);
            }

            Document doc = new Document(
                    "doc-" + String.format("%03d", i + 1),
                    title,
                    body,
                    new ArrayList<>(docTags)
            );

            documents.add(doc);
        }

        return documents;
    }

    /**
     * Generates a larger corpus for load testing.
     */
    public static List<Document> generateLargeCorpus(int count) {
        // For larger corpus, we can just call generateCorpus with different seeding
        // or create variations. For now, use the same method but note this is for benchmarking.
        return generateCorpus(count);
    }

    /**
     * Gets the predefined evaluation documents (first 100-300 from fixed corpus).
     */
    public static List<Document> getEvaluationCorpus() {
        return generateCorpus(200); // ~200 documents for evaluation
    }

    /**
     * Gets the benchmark corpus (larger, for load testing).
     */
    public static List<Document> getBenchmarkCorpus() {
        return generateCorpus(5000); // 5000 documents for benchmarking
    }

    private static int countPlaceholders(String template) {
        int count = 0;
        int index = 0;
        while ((index = template.indexOf("%s", index)) != -1) {
            count++;
            index += 2;
        }
        return count;
    }
}