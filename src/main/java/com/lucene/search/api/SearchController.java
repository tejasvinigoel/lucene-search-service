package com.lucene.search.api;

import com.lucene.search.metrics.MetricsService;
import com.lucene.search.model.Document;
import com.lucene.search.model.ErrorResponse;
import com.lucene.search.model.SearchRequest;
import com.lucene.search.model.SearchResponse;
import com.lucene.search.service.SearchService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.apache.lucene.queryparser.classic.ParseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.UUID;

/**
 * REST controller for search and document management endpoints.
 */
@RestController
@RequestMapping("/api")
public class SearchController {
    private static final Logger logger = LoggerFactory.getLogger(SearchController.class);

    private final SearchService searchService;
    private final MetricsService metricsService;

    @Autowired
    public SearchController(SearchService searchService, MetricsService metricsService) {
        this.searchService = searchService;
        this.metricsService = metricsService;
    }

    /**
     * Adds or replaces a document.
     * POST /api/documents
     */
    @PostMapping("/documents")
    public ResponseEntity<?> upsertDocument(@Valid @RequestBody Document document,
                                             HttpServletRequest request) {
        String requestId = getRequestId(request);
        long startTime = System.currentTimeMillis();

        logger.info("[{}] POST /documents - id: {}", requestId, document.getId());

        try {
            searchService.upsertDocument(document);
            metricsService.recordRequest("/api/documents", "POST", HttpStatus.OK.value(),
                    System.currentTimeMillis() - startTime);
            return ResponseEntity.ok().build();
        } catch (IOException e) {
            logger.error("[{}] Failed to upsert document", requestId, e);
            metricsService.recordRequest("/api/documents", "POST", HttpStatus.INTERNAL_SERVER_ERROR.value(),
                    System.currentTimeMillis() - startTime);
            return buildErrorResponse(requestId, request.getRequestURI(),
                    HttpStatus.INTERNAL_SERVER_ERROR, "Index Error",
                    "Failed to index document: " + e.getMessage());
        }
    }

    /**
     * Deletes a document by ID.
     * DELETE /api/documents/{id}
     */
    @DeleteMapping("/documents/{id}")
    public ResponseEntity<?> deleteDocument(@PathVariable("id") String id,
                                             HttpServletRequest request) {
        String requestId = getRequestId(request);
        long startTime = System.currentTimeMillis();

        logger.info("[{}] DELETE /documents/{}", requestId, id);

        try {
            boolean deleted = searchService.deleteDocument(id);
            if (deleted) {
                metricsService.recordRequest("/api/documents/{id}", "DELETE", HttpStatus.OK.value(),
                        System.currentTimeMillis() - startTime);
                return ResponseEntity.ok().build();
            } else {
                metricsService.recordRequest("/api/documents/{id}", "DELETE", HttpStatus.NOT_FOUND.value(),
                        System.currentTimeMillis() - startTime);
                return buildErrorResponse(requestId, request.getRequestURI(),
                        HttpStatus.NOT_FOUND, "Not Found",
                        "Document not found: " + id);
            }
        } catch (IOException e) {
            logger.error("[{}] Failed to delete document", requestId, e);
            metricsService.recordRequest("/api/documents/{id}", "DELETE", HttpStatus.INTERNAL_SERVER_ERROR.value(),
                    System.currentTimeMillis() - startTime);
            return buildErrorResponse(requestId, request.getRequestURI(),
                    HttpStatus.INTERNAL_SERVER_ERROR, "Index Error",
                    "Failed to delete document: " + e.getMessage());
        }
    }

    /**
     * Searches documents.
     * GET /api/search?q=...&page=1&pageSize=10&tags=tag1,tag2
     */
    @GetMapping("/search")
    public ResponseEntity<?> search(@Valid SearchRequest searchRequest,
                                     HttpServletRequest request) {
        String requestId = getRequestId(request);
        long startTime = System.currentTimeMillis();

        logger.info("[{}] GET /search - q: '{}', page: {}, pageSize: {}, tags: {}",
                requestId, searchRequest.getQ(), searchRequest.getPage(),
                searchRequest.getPageSize(), searchRequest.getTags());

        try {
            SearchResponse response = searchService.search(searchRequest);
            metricsService.recordRequest("/api/search", "GET", HttpStatus.OK.value(),
                    System.currentTimeMillis() - startTime);
            metricsService.recordSearchLatency(response.getQueryTimeMs());
            return ResponseEntity.ok(response);
        } catch (ParseException e) {
            logger.warn("[{}] Invalid query syntax: {}", requestId, searchRequest.getQ());
            metricsService.recordRequest("/api/search", "GET", HttpStatus.BAD_REQUEST.value(),
                    System.currentTimeMillis() - startTime);
            return buildErrorResponse(requestId, request.getRequestURI(),
                    HttpStatus.BAD_REQUEST, "Invalid Query",
                    "Query parse error: " + e.getMessage());
        } catch (IOException e) {
            logger.error("[{}] Search failed", requestId, e);
            metricsService.recordRequest("/api/search", "GET", HttpStatus.INTERNAL_SERVER_ERROR.value(),
                    System.currentTimeMillis() - startTime);
            return buildErrorResponse(requestId, request.getRequestURI(),
                    HttpStatus.INTERNAL_SERVER_ERROR, "Search Error",
                    "Search failed: " + e.getMessage());
        }
    }

    /**
     * Health check endpoint.
     * GET /api/health
     */
    @GetMapping("/health")
    public ResponseEntity<?> health(HttpServletRequest request) {
        String requestId = getRequestId(request);

        try {
            SearchService.IndexStats stats = searchService.getIndexStats();
            HealthResponse health = new HealthResponse(
                    "UP",
                    stats.isHealthy() ? "Index accessible" : "Index not initialized",
                    stats.getNumDocs(),
                    stats.getMaxDoc()
            );
            return ResponseEntity.ok(health);
        } catch (IOException e) {
            logger.error("[{}] Health check failed", requestId, e);
            HealthResponse health = new HealthResponse("DOWN", "Index error: " + e.getMessage(), 0, 0);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(health);
        }
    }

    /**
     * Metrics endpoint.
     * GET /api/metrics
     */
    @GetMapping("/metrics")
    public ResponseEntity<?> metrics(HttpServletRequest request) {
        String requestId = getRequestId(request);
        logger.debug("[{}] GET /metrics", requestId);
        return ResponseEntity.ok(metricsService.getMetrics());
    }

    /**
     * Global exception handler for validation errors.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidationError(MethodArgumentNotValidException ex,
                                                                HttpServletRequest request) {
        String requestId = getRequestId(request);
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getField() + ": " + e.getDefaultMessage())
                .reduce((a, b) -> a + "; " + b)
                .orElse("Validation failed");

        logger.warn("[{}] Validation error: {}", requestId, message);
        return buildErrorResponse(requestId, request.getRequestURI(),
                HttpStatus.BAD_REQUEST, "Validation Error", message);
    }

    @ExceptionHandler(BindException.class)
    public ResponseEntity<ErrorResponse> handleBindError(BindException ex,
                                                          HttpServletRequest request) {
        String requestId = getRequestId(request);
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getField() + ": " + e.getDefaultMessage())
                .reduce((a, b) -> a + "; " + b)
                .orElse("Validation failed");

        logger.warn("[{}] Bind error: {}", requestId, message);
        return buildErrorResponse(requestId, request.getRequestURI(),
                HttpStatus.BAD_REQUEST, "Validation Error", message);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGenericError(Exception ex,
                                                             HttpServletRequest request) {
        String requestId = getRequestId(request);
        logger.error("[{}] Unhandled error", requestId, ex);
        return buildErrorResponse(requestId, request.getRequestURI(),
                HttpStatus.INTERNAL_SERVER_ERROR, "Internal Error",
                "An unexpected error occurred");
    }

    private String getRequestId(HttpServletRequest request) {
        String requestId = request.getHeader("X-Request-ID");
        if (requestId == null || requestId.isEmpty()) {
            requestId = UUID.randomUUID().toString().substring(0, 8);
        }
        return requestId;
    }

    private ResponseEntity<ErrorResponse> buildErrorResponse(String requestId, String path,
                                                              HttpStatus status, String error, String message) {
        ErrorResponse errorResponse = new ErrorResponse(
                status.value(), error, message, path, requestId
        );
        return ResponseEntity.status(status).body(errorResponse);
    }

    /**
     * Health response model.
     */
    public static class HealthResponse {
        private String status;
        private String message;
        private int numDocs;
        private int maxDoc;

        public HealthResponse(String status, String message, int numDocs, int maxDoc) {
            this.status = status;
            this.message = message;
            this.numDocs = numDocs;
            this.maxDoc = maxDoc;
        }

        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
        public int getNumDocs() { return numDocs; }
        public void setNumDocs(int numDocs) { this.numDocs = numDocs; }
        public int getMaxDoc() { return maxDoc; }
        public void setMaxDoc(int maxDoc) { this.maxDoc = maxDoc; }
    }
}