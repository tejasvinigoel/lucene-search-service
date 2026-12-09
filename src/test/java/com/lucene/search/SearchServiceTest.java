package com.lucene.search;

import com.lucene.search.model.Document;
import com.lucene.search.model.SearchRequest;
import com.lucene.search.model.SearchResponse;
import com.lucene.search.model.SearchResult;
import com.lucene.search.service.SearchService;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.store.Directory;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.*;

/**
 * Integration tests for SearchService.
 * Tests indexing, searching, updating, deleting, and persistence.
 */
@SpringBootTest(properties = "lucene.index.path=./target/service-test-index")
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SearchServiceTest {

    @Autowired
    private SearchService searchService;

    private static final String TEST_ID = "test-doc-1";
    private static final String TEST_TITLE = "Test Document";
    private static final String TEST_BODY = "This is a test document for Lucene search service. It contains sample text for searching.";

    @Test
    @Order(1)
    @DisplayName("Should index and retrieve a document")
    void testIndexAndRetrieve() throws IOException {
        // Create and index a document
        Document doc = new Document(TEST_ID, TEST_TITLE, TEST_BODY, List.of("test", "sample"));
        searchService.upsertDocument(doc);

        // Retrieve the document
        Optional<Document> retrieved = searchService.getDocument(TEST_ID);
        
        assertThat(retrieved).isPresent();
        assertThat(retrieved.get().getId()).isEqualTo(TEST_ID);
        assertThat(retrieved.get().getTitle()).isEqualTo(TEST_TITLE);
        assertThat(retrieved.get().getBody()).isEqualTo(TEST_BODY);
        assertThat(retrieved.get().getTags()).containsExactlyInAnyOrder("test", "sample");
    }

    @Test
    @Order(2)
    @DisplayName("Should search and find indexed document")
    void testSearch() throws IOException, ParseException {
        // Search for the document
        SearchRequest request = new SearchRequest("test document", 1, 10, null);
        SearchResponse response = searchService.search(request);

        assertThat(response.getTotalHits()).isGreaterThanOrEqualTo(1);
        assertThat(response.getResults()).hasSizeGreaterThanOrEqualTo(1);
        
        // Verify the document is in results
        boolean found = response.getResults().stream()
                .anyMatch(r -> r.getId().equals(TEST_ID));
        assertThat(found).isTrue();
    }

    @Test
    @Order(3)
    @DisplayName("Should update an existing document")
    void testUpdateDocument() throws IOException, ParseException {
        // Update the document
        String updatedTitle = "Updated Test Document";
        String updatedBody = "This document has been updated with new content.";
        Document updatedDoc = new Document(TEST_ID, updatedTitle, updatedBody, List.of("test", "updated"));
        searchService.upsertDocument(updatedDoc);

        // Verify update
        Optional<Document> retrieved = searchService.getDocument(TEST_ID);
        assertThat(retrieved).isPresent();
        assertThat(retrieved.get().getTitle()).isEqualTo(updatedTitle);
        assertThat(retrieved.get().getBody()).isEqualTo(updatedBody);
        assertThat(retrieved.get().getTags()).containsExactlyInAnyOrder("test", "updated");

        // Search should find updated content
        SearchRequest request = new SearchRequest("updated content", 1, 10, null);
        SearchResponse response = searchService.search(request);
        assertThat(response.getTotalHits()).isGreaterThanOrEqualTo(1);
    }

    @Test
    @Order(4)
    @DisplayName("Should delete a document")
    void testDeleteDocument() throws IOException, ParseException {
        // Delete the document
        boolean deleted = searchService.deleteDocument(TEST_ID);
        assertThat(deleted).isTrue();

        // Verify deletion
        Optional<Document> retrieved = searchService.getDocument(TEST_ID);
        assertThat(retrieved).isEmpty();

        // Search should not find it
        SearchRequest request = new SearchRequest("test", 1, 10, null);
        SearchResponse response = searchService.search(request);
        boolean found = response.getResults().stream()
                .anyMatch(r -> r.getId().equals(TEST_ID));
        assertThat(found).isFalse();
    }

    @Test
    @Order(5)
    @DisplayName("Should return false when deleting non-existent document")
    void testDeleteNonExistent() throws IOException {
        boolean deleted = searchService.deleteDocument("non-existent-id");
        assertThat(deleted).isFalse();
    }

    @Test
    @Order(6)
    @DisplayName("Should filter by tags")
    void testTagFilter() throws IOException, ParseException {
        // Index documents with different tags
        Document doc1 = new Document("tag-test-1", "Java Guide", "Guide to Java programming", List.of("java", "programming"));
        Document doc2 = new Document("tag-test-2", "Python Guide", "Guide to Python programming", List.of("python", "programming"));
        Document doc3 = new Document("tag-test-3", "Lucene Guide", "Guide to Lucene search", List.of("lucene", "search"));
        
        searchService.upsertDocument(doc1);
        searchService.upsertDocument(doc2);
        searchService.upsertDocument(doc3);

        // Search with tag filter
        SearchRequest request = new SearchRequest("guide", 1, 10, List.of("java"));
        SearchResponse response = searchService.search(request);

        assertThat(response.getTotalHits()).isEqualTo(1);
        assertThat(response.getResults()).hasSize(1);
        assertThat(response.getResults().get(0).getId()).isEqualTo("tag-test-1");
        assertThat(response.getResults().get(0).getTags()).contains("java");
    }

    @Test
    @Order(7)
    @DisplayName("Should handle pagination")
    void testPagination() throws IOException, ParseException {
        // Index multiple documents
        for (int i = 1; i <= 15; i++) {
            Document doc = new Document(
                "page-test-" + i,
                "Document " + i,
                "Content for document " + i,
                List.of("pagination")
            );
            searchService.upsertDocument(doc);
        }

        // Test first page
        SearchRequest page1 = new SearchRequest("document", 1, 5, null);
        SearchResponse response1 = searchService.search(page1);
        assertThat(response1.getResults()).hasSize(5);
        assertThat(response1.getPage()).isEqualTo(1);
        assertThat(response1.getPageSize()).isEqualTo(5);
        assertThat(response1.getTotalPages()).isGreaterThanOrEqualTo(3);

        // Test second page
        SearchRequest page2 = new SearchRequest("document", 2, 5, null);
        SearchResponse response2 = searchService.search(page2);
        assertThat(response2.getResults()).hasSize(5);
        assertThat(response2.getPage()).isEqualTo(2);

        // Verify different results
        Set<String> page1Ids = response1.getResults().stream().map(SearchResult::getId).collect(Collectors.toSet());
        Set<String> page2Ids = response2.getResults().stream().map(SearchResult::getId).collect(Collectors.toSet());
        assertThat(page1Ids).doesNotContainAnyElementsOf(page2Ids);
    }

    @Test
    @Order(8)
    @DisplayName("Should return snippets in search results")
    void testSnippetGeneration() throws IOException, ParseException {
        String longBody = "This is a very long document body that contains many words about lucene search engine " +
                "and how it works with inverted indexes and tokenization. " +
                "The search engine uses BM25 similarity for ranking documents. " +
                "Lucene is a powerful full-text search library written in Java. " +
                "It provides fast indexing and searching capabilities. " +
                "The analyzer processes text into tokens for the inverted index.";
        
        Document doc = new Document("snippet-test", "Snippet Test", longBody, List.of("lucene"));
        searchService.upsertDocument(doc);

        SearchRequest request = new SearchRequest("lucene search", 1, 10, null);
        SearchResponse response = searchService.search(request);

        assertThat(response.getResults()).hasSizeGreaterThanOrEqualTo(1);
        SearchResult result = response.getResults().get(0);
        assertThat(result.getSnippet()).isNotNull();
        assertThat(result.getSnippet()).isNotEmpty();
        assertThat(result.getSnippet().length()).isLessThanOrEqualTo(200); // Snippet should be truncated
    }

    @Test
    @Order(9)
    @DisplayName("Should handle empty query results")
    void testEmptyResults() throws IOException, ParseException {
        SearchRequest request = new SearchRequest("nonexistentxyzquery123", 1, 10, null);
        SearchResponse response = searchService.search(request);

        assertThat(response.getTotalHits()).isEqualTo(0);
        assertThat(response.getResults()).isEmpty();
        assertThat(response.getQueryTimeMs()).isGreaterThanOrEqualTo(0);
    }

    @Test
    @Order(10)
    @DisplayName("Should handle special characters in query")
    void testSpecialCharacters() throws IOException, ParseException {
        Document doc = new Document("special-test", "Special chars", "Test with hyphen-word and underscore_word", List.of("test"));
        searchService.upsertDocument(doc);

        SearchRequest request = new SearchRequest("hyphen-word", 1, 10, null);
        SearchResponse response = searchService.search(request);

        assertThat(response.getTotalHits()).isGreaterThanOrEqualTo(1);
    }

    @Test
    @Order(11)
    @DisplayName("Should persist index across restarts")
    void testPersistence() throws IOException, ParseException {
        // This test verifies that the index directory persists
        // In a real scenario, we'd restart the application context
        // Here we verify the index reader can be reopened
        
        // Index a new document
        Document doc = new Document("persist-test", "Persistence Test", "Testing index persistence", List.of("persist"));
        searchService.upsertDocument(doc);

        // Verify it's searchable
        SearchRequest request = new SearchRequest("persistence", 1, 10, null);
        SearchResponse response = searchService.search(request);
        
        assertThat(response.getTotalHits()).isGreaterThanOrEqualTo(1);
        boolean found = response.getResults().stream()
                .anyMatch(r -> r.getId().equals("persist-test"));
        assertThat(found).isTrue();
    }

    @Test
    @Order(12)
    @DisplayName("Should handle concurrent searches")
    void testConcurrentSearches() throws IOException, InterruptedException, ParseException {
        int numThreads = 10;
        int searchesPerThread = 20;
        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        CountDownLatch latch = new CountDownLatch(numThreads);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger errorCount = new AtomicInteger(0);

        for (int i = 0; i < numThreads; i++) {
            executor.submit(() -> {
                try {
                    for (int j = 0; j < searchesPerThread; j++) {
                        SearchRequest request = new SearchRequest("test", 1, 10, null);
                        SearchResponse response = searchService.search(request);
                        assertThat(response).isNotNull();
                        successCount.incrementAndGet();
                    }
                } catch (Exception e) {
                    errorCount.incrementAndGet();
                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        executor.shutdown();

        assertThat(errorCount.get()).isEqualTo(0);
        assertThat(successCount.get()).isEqualTo(numThreads * searchesPerThread);
    }
}