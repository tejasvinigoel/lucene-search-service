package com.lucene.search.model;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Search request parameters.
 */
public class SearchRequest {
    @NotBlank(message = "Query string is required")
    @Size(max = 1024, message = "Query must not exceed 1024 characters")
    private String q;

    @Min(value = 1, message = "Page must be at least 1")
    private int page = 1;

    @Min(value = 1, message = "Page size must be at least 1")
    @Max(value = 100, message = "Page size must not exceed 100")
    private int pageSize = 10;

    private List<String> tags;

    // Default constructor for Jackson
    public SearchRequest() {}

    public SearchRequest(String q, int page, int pageSize, List<String> tags) {
        this.q = q;
        this.page = page;
        this.pageSize = pageSize;
        this.tags = tags;
    }

    public String getQ() {
        return q;
    }

    public void setQ(String q) {
        this.q = q;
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

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags;
    }

    public int getOffset() {
        return (page - 1) * pageSize;
    }

    @Override
    public String toString() {
        return "SearchRequest{" +
                "q='" + q + '\'' +
                ", page=" + page +
                ", pageSize=" + pageSize +
                ", tags=" + tags +
                '}';
    }
}