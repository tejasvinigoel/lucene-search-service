package com.lucene.search.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Individual search result with document info, score, and snippet.
 */
public class SearchResult {
    @JsonProperty("id")
    private String id;

    @JsonProperty("title")
    private String title;

    @JsonProperty("score")
    private float score;

    @JsonProperty("snippet")
    private String snippet;

    @JsonProperty("tags")
    private List<String> tags;

    @JsonProperty("updatedAt")
    private String updatedAt;

    // Default constructor for Jackson
    public SearchResult() {}

    public SearchResult(String id, String title, float score, String snippet, List<String> tags, String updatedAt) {
        this.id = id;
        this.title = title;
        this.score = score;
        this.snippet = snippet;
        this.tags = tags;
        this.updatedAt = updatedAt;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public float getScore() {
        return score;
    }

    public void setScore(float score) {
        this.score = score;
    }

    public String getSnippet() {
        return snippet;
    }

    public void setSnippet(String snippet) {
        this.snippet = snippet;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(String updatedAt) {
        this.updatedAt = updatedAt;
    }

    @Override
    public String toString() {
        return "SearchResult{" +
                "id='" + id + '\'' +
                ", title='" + title + '\'' +
                ", score=" + score +
                ", snippet='" + snippet + '\'' +
                ", tags=" + tags +
                ", updatedAt='" + updatedAt + '\'' +
                '}';
    }
}