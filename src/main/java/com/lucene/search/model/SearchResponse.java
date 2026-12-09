package com.lucene.search.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Search response with results and pagination info.
 */
public class SearchResponse {
    @JsonProperty("results")
    private List<SearchResult> results;

    @JsonProperty("totalHits")
    private long totalHits;

    @JsonProperty("page")
    private int page;

    @JsonProperty("pageSize")
    private int pageSize;

    @JsonProperty("totalPages")
    private int totalPages;

    @JsonProperty("queryTimeMs")
    private long queryTimeMs;

    // Default constructor for Jackson
    public SearchResponse() {}

    public SearchResponse(List<SearchResult> results, long totalHits, int page, int pageSize, long queryTimeMs) {
        this.results = results;
        this.totalHits = totalHits;
        this.page = page;
        this.pageSize = pageSize;
        this.totalPages = pageSize > 0 ? (int) Math.ceil((double) totalHits / pageSize) : 0;
        this.queryTimeMs = queryTimeMs;
    }

    public List<SearchResult> getResults() {
        return results;
    }

    public void setResults(List<SearchResult> results) {
        this.results = results;
    }

    public long getTotalHits() {
        return totalHits;
    }

    public void setTotalHits(long totalHits) {
        this.totalHits = totalHits;
    }

    public int getPage() {
        return page;
    }

    public void setPage(int page) {
        this.page = page;
    }

    public int getPageSize() {
        return pageSize;
    }

    public void setPageSize(int pageSize) {
        this.pageSize = pageSize;
    }

    public int getTotalPages() {
        return totalPages;
    }

    public void setTotalPages(int totalPages) {
        this.totalPages = totalPages;
    }

    public long getQueryTimeMs() {
        return queryTimeMs;
    }

    public void setQueryTimeMs(long queryTimeMs) {
        this.queryTimeMs = queryTimeMs;
    }

    @Override
    public String toString() {
        return "SearchResponse{" +
                "results=" + (results != null ? results.size() : 0) + " items" +
                ", totalHits=" + totalHits +
                ", page=" + page +
                ", pageSize=" + pageSize +
                ", totalPages=" + totalPages +
                ", queryTimeMs=" + queryTimeMs +
                '}';
    }
}