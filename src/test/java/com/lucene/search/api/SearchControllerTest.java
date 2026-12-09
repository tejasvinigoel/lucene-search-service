package com.lucene.search.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucene.search.model.Document;
import com.lucene.search.model.SearchResponse;
import com.lucene.search.service.SearchService;
import org.junit.jupiter.api.*;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * API integration tests for SearchController.
 * Tests all endpoints with success cases and invalid inputs.
 */
@SpringBootTest(properties = "lucene.index.path=./target/controller-test-index")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SearchControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SearchService searchService;

    private static final String TEST_DOC_ID = "api-test-doc";

    @BeforeEach
    void setUp() throws Exception {
        // Clean up any existing test document
        try {
            searchService.deleteDocument(TEST_DOC_ID);
        } catch (Exception ignored) {}
    }

    @Test
    @Order(1)
    @DisplayName("POST /documents - should create a document")
    void testCreateDocument() throws Exception {
        Document doc = new Document(TEST_DOC_ID, "API Test Document", "Content for API testing", List.of("api", "test"));

        mockMvc.perform(post("/api/documents")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(doc)))
                .andExpect(status().isOk());

        // Verify document was indexed
        var retrieved = searchService.getDocument(TEST_DOC_ID);
        assertThat(retrieved).isPresent();
        assertThat(retrieved.get().getTitle()).isEqualTo("API Test Document");
    }

    @Test
    @Order(2)
    @DisplayName("POST /documents - should update existing document")
    void testUpdateDocument() throws Exception {
        // Create initial document
        Document doc1 = new Document(TEST_DOC_ID, "Original Title", "Original content", List.of("original"));
        searchService.upsertDocument(doc1);

        // Update via API
        Document doc2 = new Document(TEST_DOC_ID, "Updated Title", "Updated content", List.of("updated"));
        
        mockMvc.perform(post("/api/documents")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(doc2)))
                .andExpect(status().isOk());

        // Verify update
        var retrieved = searchService.getDocument(TEST_DOC_ID);
        assertThat(retrieved).isPresent();
        assertThat(retrieved.get().getTitle()).isEqualTo("Updated Title");
        assertThat(retrieved.get().getTags()).containsExactlyInAnyOrder("updated");
    }

    @Test
    @Order(3)
    @DisplayName("POST /documents - should reject empty ID")
    void testCreateDocumentEmptyId() throws Exception {
        Document doc = new Document("", "Title", "Content", List.of("test"));

        mockMvc.perform(post("/api/documents")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(doc)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Validation Error"))
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    @Order(4)
    @DisplayName("POST /documents - should reject missing title")
    void testCreateDocumentMissingTitle() throws Exception {
        Document doc = new Document(TEST_DOC_ID, "", "Content", List.of("test"));

        mockMvc.perform(post("/api/documents")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(doc)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Validation Error"));
    }

    @Test
    @Order(5)
    @DisplayName("POST /documents - should reject missing body")
    void testCreateDocumentMissingBody() throws Exception {
        Document doc = new Document(TEST_DOC_ID, "Title", null, List.of("test"));

        mockMvc.perform(post("/api/documents")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(doc)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Validation Error"));
    }

    @Test
    @Order(6)
    @DisplayName("POST /documents - should reject oversized body")
    void testCreateDocumentOversizedBody() throws Exception {
        String hugeBody = "x".repeat(1048577); // > 1MB
        Document doc = new Document(TEST_DOC_ID, "Title", hugeBody, List.of("test"));

        mockMvc.perform(post("/api/documents")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(doc)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Validation Error"));
    }

    @Test
    @Order(7)
    @DisplayName("DELETE /documents/{id} - should delete document")
    void testDeleteDocument() throws Exception {
        // Create document first
        Document doc = new Document(TEST_DOC_ID, "To Delete", "Content to delete", List.of("delete"));
        searchService.upsertDocument(doc);

        mockMvc.perform(delete("/api/documents/{id}", TEST_DOC_ID))
                .andExpect(status().isOk());

        // Verify deletion
        var retrieved = searchService.getDocument(TEST_DOC_ID);
        assertThat(retrieved).isEmpty();
    }

    @Test
    @Order(8)
    @DisplayName("DELETE /documents/{id} - should return 404 for non-existent")
    void testDeleteNonExistent() throws Exception {
        mockMvc.perform(delete("/api/documents/{id}", "non-existent-id"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Document not found: non-existent-id"));
    }

    @Test
    @Order(9)
    @DisplayName("GET /search - should search successfully")
    void testSearch() throws Exception {
        // Index a document
        Document doc = new Document("search-test-1", "Searchable Document", "This document is searchable with lucene", List.of("search"));
        searchService.upsertDocument(doc);

        mockMvc.perform(get("/api/search")
                .param("q", "lucene")
                .param("page", "1")
                .param("pageSize", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results").isArray())
                .andExpect(jsonPath("$.totalHits").value(greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.pageSize").value(10))
                .andExpect(jsonPath("$.queryTimeMs").exists());
    }

    @Test
    @Order(10)
    @DisplayName("GET /search - should support tag filtering")
    void testSearchWithTagFilter() throws Exception {
        // Index documents with different tags
        searchService.upsertDocument(new Document("tag-1", "Java Doc", "Java programming guide", List.of("java")));
        searchService.upsertDocument(new Document("tag-2", "Python Doc", "Python programming guide", List.of("python")));

        mockMvc.perform(get("/api/search")
                .param("q", "programming")
                .param("tags", "java"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalHits").value(1))
                .andExpect(jsonPath("$.results[0].id").value("tag-1"))
                .andExpect(jsonPath("$.results[0].tags").value(hasItem("java")));
    }

    @Test
    @Order(11)
    @DisplayName("GET /search - should handle pagination")
    void testSearchPagination() throws Exception {
        // Index multiple documents
        for (int i = 1; i <= 25; i++) {
            searchService.upsertDocument(new Document("page-" + i, "Doc " + i, "Content " + i, List.of("page")));
        }

        // Page 1
        var result1 = mockMvc.perform(get("/api/search")
                .param("q", "doc")
                .param("tags", "page")
                .param("page", "1")
                .param("pageSize", "10"))
                .andExpect(status().isOk())
                .andReturn();

        SearchResponse response1 = objectMapper.readValue(result1.getResponse().getContentAsString(), SearchResponse.class);
        assertThat(response1.getResults()).hasSize(10);
        assertThat(response1.getPage()).isEqualTo(1);
        assertThat(response1.getTotalPages()).isEqualTo(3);

        // Page 2
        var result2 = mockMvc.perform(get("/api/search")
                .param("q", "doc")
                .param("tags", "page")
                .param("page", "2")
                .param("pageSize", "10"))
                .andExpect(status().isOk())
                .andReturn();

        SearchResponse response2 = objectMapper.readValue(result2.getResponse().getContentAsString(), SearchResponse.class);
        assertThat(response2.getResults()).hasSize(10);
        assertThat(response2.getPage()).isEqualTo(2);

        // Page 3
        var result3 = mockMvc.perform(get("/api/search")
                .param("q", "doc")
                .param("tags", "page")
                .param("page", "3")
                .param("pageSize", "10"))
                .andExpect(status().isOk())
                .andReturn();

        SearchResponse response3 = objectMapper.readValue(result3.getResponse().getContentAsString(), SearchResponse.class);
        assertThat(response3.getResults()).hasSize(5);
        assertThat(response3.getPage()).isEqualTo(3);
    }

    @Test
    @Order(12)
    @DisplayName("GET /search - should reject empty query")
    void testSearchEmptyQuery() throws Exception {
        mockMvc.perform(get("/api/search")
                .param("q", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Validation Error"));
    }

    @Test
    @Order(13)
    @DisplayName("GET /search - should reject oversized query")
    void testSearchOversizedQuery() throws Exception {
        String hugeQuery = "x".repeat(1025);
        mockMvc.perform(get("/api/search")
                .param("q", hugeQuery))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Validation Error"));
    }

    @Test
    @Order(14)
    @DisplayName("GET /search - should reject invalid page number")
    void testSearchInvalidPage() throws Exception {
        mockMvc.perform(get("/api/search")
                .param("q", "test")
                .param("page", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Validation Error"));
    }

    @Test
    @Order(15)
    @DisplayName("GET /search - should reject invalid page size")
    void testSearchInvalidPageSize() throws Exception {
        mockMvc.perform(get("/api/search")
                .param("q", "test")
                .param("pageSize", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Validation Error"));
    }

    @Test
    @Order(16)
    @DisplayName("GET /search - should handle malformed query syntax gracefully")
    void testSearchMalformedQuery() throws Exception {
        // Query with unbalanced parentheses should produce a consistent client error.
        mockMvc.perform(get("/api/search")
                .param("q", "test ("))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid Query"));
    }

    @Test
    @Order(17)
    @DisplayName("GET /health - should return health status")
    void testHealth() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.numDocs").exists())
                .andExpect(jsonPath("$.maxDoc").exists());
    }

    @Test
    @Order(18)
    @DisplayName("GET /metrics - should return metrics")
    void testMetrics() throws Exception {
        mockMvc.perform(get("/api/metrics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestCounts").exists())
                .andExpect(jsonPath("$.errorCounts").exists())
                .andExpect(jsonPath("$.latencyStats").exists())
                .andExpect(jsonPath("$.totalSearches").exists());
    }

    @Test
    @Order(19)
    @DisplayName("Should return consistent error response format")
    void testErrorResponseFormat() throws Exception {
        mockMvc.perform(post("/api/documents")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}")) // Empty JSON
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Validation Error"))
                .andExpect(jsonPath("$.message").exists())
                .andExpect(jsonPath("$.path").value("/api/documents"))
                .andExpect(jsonPath("$.requestId").exists());
    }

    @Test
    @Order(20)
    @DisplayName("Search results should include snippets")
    void testSearchSnippets() throws Exception {
        String longBody = "This is a very long document about lucene search engine and how it works " +
                "with inverted indexes and tokenization for full text search capabilities.";
        searchService.upsertDocument(new Document("snippet-doc", "Snippet Doc", longBody, List.of("test")));

        var result = mockMvc.perform(get("/api/search")
                .param("q", "lucene search")
                .param("page", "1")
                .param("pageSize", "10"))
                .andExpect(status().isOk())
                .andReturn();

        SearchResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), SearchResponse.class);
        assertThat(response.getResults()).hasSizeGreaterThanOrEqualTo(1);
        assertThat(response.getResults().get(0).getSnippet()).isNotNull();
        assertThat(response.getResults().get(0).getSnippet()).isNotEmpty();
    }

    @Test
    @Order(21)
    @DisplayName("Static search UI is included in the application resources")
    void testSearchUiResource() throws Exception {
        ClassPathResource ui = new ClassPathResource("static/index.html");
        assertThat(ui.exists()).isTrue();
        try (var content = ui.getInputStream()) {
            assertThat(new String(content.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                    .contains("Lucene Search");
        }
    }
}