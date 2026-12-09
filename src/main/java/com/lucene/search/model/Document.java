package com.lucene.search.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Document model for the search service.
 * Represents a searchable document with title, body, tags, and metadata.
 */
public class Document {
    @NotBlank(message = "Document ID is required")
    @Size(max = 256, message = "Document ID must not exceed 256 characters")
    @JsonProperty("id")
    private String id;

    @NotBlank(message = "Title is required")
    @Size(max = 512, message = "Title must not exceed 512 characters")
    @JsonProperty("title")
    private String title;

    @NotNull(message = "Body is required")
    @Size(max = 1048576, message = "Body must not exceed 1MB")
    @JsonProperty("body")
    private String body;

    @JsonProperty("tags")
    private List<String> tags;

    @JsonProperty("updatedAt")
    private Instant updatedAt;

    // Default constructor for Jackson
    public Document() {
        this.updatedAt = Instant.now();
    }

    public Document(String id, String title, String body, List<String> tags) {
        this.id = id;
        this.title = title;
        this.body = body;
        this.tags = tags != null ? tags : List.of();
        this.updatedAt = Instant.now();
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

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags != null ? tags : List.of();
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Document document = (Document) o;
        return Objects.equals(id, document.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return "Document{" +
                "id='" + id + '\'' +
                ", title='" + title + '\'' +
                ", body='" + (body != null ? body.substring(0, Math.min(50, body.length())) + "..." : "null") + '\'' +
                ", tags=" + tags +
                ", updatedAt=" + updatedAt +
                '}';
    }
}