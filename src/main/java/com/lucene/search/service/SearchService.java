package com.lucene.search.service;

import com.lucene.search.model.Document;
import com.lucene.search.model.SearchRequest;
import com.lucene.search.model.SearchResponse;
import com.lucene.search.model.SearchResult;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.*;
import org.apache.lucene.index.*;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.search.*;
import org.apache.lucene.analysis.TokenStream;

import org.apache.lucene.search.highlight.*;
import org.apache.lucene.store.Directory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.StringReader;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Core search service for indexing and searching documents.
 * Thread-safe implementation using ReadWriteLock for concurrent access.
 */
@Service
public class SearchService {
    private static final Logger logger = LoggerFactory.getLogger(SearchService.class);
    private static final String ID_FIELD = "id";
    private static final String TITLE_FIELD = "title";
    private static final String BODY_FIELD = "body";
    private static final String TAGS_FIELD = "tags";
    private static final String UPDATED_AT_FIELD = "updatedAt";

    private final Directory directory;
    private final Analyzer analyzer;
    private final IndexWriter indexWriter;
    @Value("${lucene.search.title-boost:2.0}")
    private float titleBoost = 2.0f;
    private final ReadWriteLock rwLock = new ReentrantReadWriteLock();
    private volatile IndexReader indexReader;
    private volatile IndexSearcher indexSearcher;

    public SearchService(Directory directory,
                         @Qualifier("standardAnalyzer") Analyzer analyzer,
                         IndexWriter indexWriter) {
        this.directory = directory;
        this.analyzer = analyzer;
        this.indexWriter = indexWriter;
    }

    @PostConstruct
    public void init() throws IOException {
        refreshSearcher();
        logger.info("SearchService initialized with index at: {}", directory.toString());
    }

    @PreDestroy
    public void shutdown() throws IOException {
        if (indexReader != null) {
            indexReader.close();
        }
        if (indexWriter != null) {
            indexWriter.close();
        }
        logger.info("SearchService shut down");
    }

    /**
     * Adds or replaces a document in the index.
     * Uses ReadWriteLock to ensure thread safety.
     */
    public void upsertDocument(Document doc) throws IOException {
        String requestId = UUID.randomUUID().toString().substring(0, 8);
        logger.info("[{}] Upserting document: {}", requestId, doc.getId());

        rwLock.writeLock().lock();
        try {
            // Delete existing document with same ID if present
            indexWriter.deleteDocuments(new Term(ID_FIELD, doc.getId()));

            // Create new document
            org.apache.lucene.document.Document luceneDoc = toLuceneDocument(doc);
            indexWriter.addDocument(luceneDoc);

            // Commit changes to make them visible
            indexWriter.commit();

            // Refresh searcher to see new changes
            refreshSearcher();

            logger.info("[{}] Document upserted successfully: {}", requestId, doc.getId());
        } catch (IOException e) {
            logger.error("[{}] Failed to upsert document: {}", requestId, doc.getId(), e);
            throw e;
        } finally {
            rwLock.writeLock().unlock();
        }
    }

    /**
     * Deletes a document by ID.
     */
    public boolean deleteDocument(String id) throws IOException {
        String requestId = UUID.randomUUID().toString().substring(0, 8);
        logger.info("[{}] Deleting document: {}", requestId, id);

        rwLock.writeLock().lock();
        try {
            Query documentQuery = new TermQuery(new Term(ID_FIELD, id));
            boolean exists = indexSearcher.search(documentQuery, 1).totalHits.value > 0;
            if (exists) {
                indexWriter.deleteDocuments(new Term(ID_FIELD, id));
                indexWriter.commit();
                refreshSearcher();
                logger.info("[{}] Document deleted: {}", requestId, id);
                return true;
            } else {
                logger.warn("[{}] Document not found for deletion: {}", requestId, id);
                return false;
            }
        } catch (IOException e) {
            logger.error("[{}] Failed to delete document: {}", requestId, id, e);
            throw e;
        } finally {
            rwLock.writeLock().unlock();
        }
    }

    /**
     * Searches the index with the given request parameters.
     */
    public SearchResponse search(SearchRequest request) throws IOException, ParseException {
        String requestId = UUID.randomUUID().toString().substring(0, 8);
        long startTime = System.currentTimeMillis();

        logger.debug("[{}] Search request: q='{}', page={}, pageSize={}, tags={}",
                requestId, request.getQ(), request.getPage(), request.getPageSize(), request.getTags());

        rwLock.readLock().lock();
        try {
            // QueryParser instances are mutable; use one per request for concurrent searches.
            Map<String, Float> boosts = new HashMap<>();
            boosts.put(TITLE_FIELD, titleBoost);
            boosts.put(BODY_FIELD, 1.0f);
            Query query = new MultiFieldQueryParser(
                    new String[]{TITLE_FIELD, BODY_FIELD}, analyzer, boosts).parse(request.getQ());

            // Add tag filter if specified
            if (request.getTags() != null && !request.getTags().isEmpty()) {
                BooleanQuery.Builder builder = new BooleanQuery.Builder();
                builder.add(query, BooleanClause.Occur.MUST);

                for (String tag : request.getTags()) {
                    Query tagQuery = new TermQuery(new Term(TAGS_FIELD, tag.toLowerCase()));
                    builder.add(tagQuery, BooleanClause.Occur.MUST);
                }
                query = builder.build();
            }

            // Execute search
            int offset = request.getOffset();
            int limit = request.getPageSize();
            TopDocs topDocs = indexSearcher.searchAfter(null, query, offset + limit);

            // Extract results
            List<SearchResult> results = new ArrayList<>();
            ScoreDoc[] scoreDocs = topDocs.scoreDocs;

            // Apply pagination
            int start = Math.min(offset, scoreDocs.length);
            int end = Math.min(start + limit, scoreDocs.length);

            for (int i = start; i < end; i++) {
                ScoreDoc scoreDoc = scoreDocs[i];
                org.apache.lucene.document.Document doc = indexSearcher.doc(scoreDoc.doc);

                // Generate snippet
                String snippet = generateSnippet(doc.get(BODY_FIELD), query);

                SearchResult result = new SearchResult(
                        doc.get(ID_FIELD),
                        doc.get(TITLE_FIELD),
                        scoreDoc.score,
                        snippet,
                        doc.getValues(TAGS_FIELD) != null ? List.of(doc.getValues(TAGS_FIELD)) : List.of(),
                        doc.get(UPDATED_AT_FIELD)
                );
                results.add(result);
            }

            long totalHits = topDocs.totalHits.value;
            long queryTimeMs = System.currentTimeMillis() - startTime;

            SearchResponse response = new SearchResponse(results, totalHits,
                    request.getPage(), request.getPageSize(), queryTimeMs);

            logger.debug("[{}] Search completed: {} hits in {}ms", requestId, totalHits, queryTimeMs);
            return response;

        } catch (ParseException e) {
            logger.warn("[{}] Invalid query syntax: {}", requestId, request.getQ(), e);
            throw e;
        } catch (IOException e) {
            logger.error("[{}] Search failed", requestId, e);
            throw e;
        } finally {
            rwLock.readLock().unlock();
        }
    }

    /**
     * Gets a document by ID.
     */
    public Optional<Document> getDocument(String id) throws IOException {
        rwLock.readLock().lock();
        try {
            Query query = new TermQuery(new Term(ID_FIELD, id));
            TopDocs topDocs = indexSearcher.search(query, 1);

            if (topDocs.totalHits.value > 0) {
                org.apache.lucene.document.Document doc = indexSearcher.doc(topDocs.scoreDocs[0].doc);
                return Optional.of(fromLuceneDocument(doc));
            }
            return Optional.empty();
        } finally {
            rwLock.readLock().unlock();
        }
    }

    /**
     * Refreshes the IndexSearcher to see latest changes.
     * Uses IndexReader.openIfChanged for efficient reopening.
     */
    private void refreshSearcher() throws IOException {
        if (indexReader == null) {
            // First initialization - no existing reader
            // Handle case where index might be empty (no segments yet)
            IndexReader newReader;
            try {
                newReader = DirectoryReader.open(directory);
            } catch (IndexNotFoundException e) {
                // Index doesn't exist yet - create a new empty reader by committing the writer
                if (indexWriter != null) {
                    indexWriter.commit();
                }
                newReader = DirectoryReader.open(directory);
            }
            indexReader = newReader;
            indexSearcher = new IndexSearcher(indexReader);
            logger.info("Index searcher initialized: {} docs", indexReader.numDocs());
        } else {
            IndexReader newReader = DirectoryReader.openIfChanged((DirectoryReader) indexReader);
            if (newReader != null) {
                indexReader.close();
                indexReader = newReader;
                indexSearcher = new IndexSearcher(indexReader);
                logger.debug("Index searcher refreshed: {} docs", indexReader.numDocs());
            }
        }
    }

    /**
     * Converts our Document model to Lucene Document.
     */
    private org.apache.lucene.document.Document toLuceneDocument(Document doc) {
        org.apache.lucene.document.Document luceneDoc = new org.apache.lucene.document.Document();

        // ID - stored, not analyzed, for exact matching
        luceneDoc.add(new StringField(ID_FIELD, doc.getId(), Field.Store.YES));

        // Title - analyzed for search, stored for display
        luceneDoc.add(new TextField(TITLE_FIELD, doc.getTitle(), Field.Store.YES));

        // Body - analyzed for search, stored for snippet generation
        luceneDoc.add(new TextField(BODY_FIELD, doc.getBody(), Field.Store.YES));

        // Tags - stored as keyword for exact filtering, also analyzed for search
        if (doc.getTags() != null && !doc.getTags().isEmpty()) {
            for (String tag : doc.getTags()) {
                // Store as keyword for exact filtering
                luceneDoc.add(new StringField(TAGS_FIELD, tag.toLowerCase(), Field.Store.YES));
                // Also add as analyzed text field for tag search
                luceneDoc.add(new TextField("tags_text", tag, Field.Store.NO));
            }
        }

        // UpdatedAt - stored and indexed for sorting
        String updatedAtStr = DateTimeFormatter.ISO_INSTANT.format(doc.getUpdatedAt());
        luceneDoc.add(new StringField(UPDATED_AT_FIELD, updatedAtStr, Field.Store.YES));
        luceneDoc.add(new LongPoint(UPDATED_AT_FIELD + "_sort", doc.getUpdatedAt().toEpochMilli()));

        return luceneDoc;
    }

    /**
     * Converts Lucene Document to our Document model.
     */
    private Document fromLuceneDocument(org.apache.lucene.document.Document doc) {
        Document document = new Document();
        document.setId(doc.get(ID_FIELD));
        document.setTitle(doc.get(TITLE_FIELD));
        document.setBody(doc.get(BODY_FIELD));
        // Tags are stored as separate StringFields with same name, need getValues()
        String[] tagValues = doc.getValues(TAGS_FIELD);
        document.setTags(tagValues != null ? List.of(tagValues) : List.of());
        document.setUpdatedAt(Instant.parse(doc.get(UPDATED_AT_FIELD)));
        return document;
    }

    /**
     * Generates a search snippet from the body text.
     */
    private String generateSnippet(String body, Query query) {
        if (body == null || body.isEmpty()) {
            return "";
        }

        try (StringReader reader = new StringReader(body)) {
            TokenStream tokenStream = analyzer.tokenStream(BODY_FIELD, reader);
            Highlighter highlighter = new Highlighter(
                    new SimpleHTMLFormatter(), new QueryScorer(query));
            highlighter.setTextFragmenter(new SimpleFragmenter(150));
            TextFragment[] fragments = highlighter.getBestTextFragments(tokenStream, body, false, 1);

            if (fragments.length > 0 && fragments[0] != null) {
                return fragments[0].toString();
            }
        } catch (IOException | InvalidTokenOffsetsException e) {
            logger.debug("Failed to generate snippet, using fallback", e);
        }

        // Fallback: return first 150 characters
        return body.length() > 150 ? body.substring(0, 150) + "..." : body;
    }

    /**
     * Returns index statistics for health/metrics.
     */
    public IndexStats getIndexStats() throws IOException {
        rwLock.readLock().lock();
        try {
            if (indexReader == null) {
                return new IndexStats(0, 0, false);
            }
            return new IndexStats(
                    indexReader.numDocs(),
                    indexReader.maxDoc(),
                    true
            );
        } finally {
            rwLock.readLock().unlock();
        }
    }

    /**
     * Index statistics.
     */
    public static class IndexStats {
        private final int numDocs;
        private final int maxDoc;
        private final boolean healthy;

        public IndexStats(int numDocs, int maxDoc, boolean healthy) {
            this.numDocs = numDocs;
            this.maxDoc = maxDoc;
            this.healthy = healthy;
        }

        public int getNumDocs() { return numDocs; }
        public int getMaxDoc() { return maxDoc; }
        public boolean isHealthy() { return healthy; }
    }
}