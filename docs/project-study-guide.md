# Lucene Search Service — Project Study Guide

Use this guide to understand and explain the project in an interview. It describes
the current implementation and calls out evidence that still needs to be measured
or strengthened. Do not present example values from older README output as
benchmark or relevance results.

## Project summary

This is a single-process Java 17 and Spring Boot REST service backed by one local
Apache Lucene filesystem index. It accepts document writes and search requests,
uses Lucene's StandardAnalyzer and BM25 scoring, and returns ranked results with
tag filters, pagination, and snippets.

The project is intended to demonstrate search and backend fundamentals on a
small generated technical-document corpus. It is not a distributed search
platform, a production multi-tenant system, an Azure deployment, or evidence of
production SLA ownership.

## The request-to-result flow

### Adding or replacing a document

1. A client sends `POST /api/documents` with an ID, title, body, and optional tags.
2. Spring MVC binds the JSON to the `Document` model and applies Bean Validation.
3. `SearchController` calls `SearchService`; the HTTP layer does not expose
   Lucene types.
4. `SearchService` takes its write lock, deletes any existing Lucene document
   with the same exact ID, converts the model into indexed/stored Lucene fields,
   adds it to `IndexWriter`, commits, and refreshes the search reader.
5. On successful completion the API returns success; an indexing `IOException`
   is logged and mapped to an error response.

The ID and tags are exact-match `StringField`s. Title and body are analyzed
`TextField`s and stored so the API can return the title and build snippets.
`updatedAt` is stored as an ISO timestamp and also indexed as a `LongPoint`.

### Searching

1. A client calls `GET /api/search` with `q`, optional tags, page, and page size.
2. Spring binds the query parameters to `SearchRequest`. Validation rejects blank
   or oversized query strings and out-of-range pagination.
3. `SearchController` invokes `SearchService`.
4. The service creates a query parser per request (the parser is mutable), uses
   `MultiFieldQueryParser` across title and body, boosts title matches, and
   combines any exact tag constraints with the text query.
5. Lucene's `IndexSearcher` scores matching documents using BM25. The requested
   page is selected and stored fields are read for the response.
6. A Lucene Highlighter uses the query to create a short body fragment. Results
   include the document ID, title, score, snippet, tags, and update timestamp.
7. The controller returns a consistent response model and records request and
   search metrics.

### Deleting a document

1. The client calls `DELETE /api/documents/{id}`.
2. Under the write lock, the service checks the current searcher for the ID.
3. If present, it deletes by exact ID, commits, refreshes the reader, and returns
   `true`. If absent, it returns `false`; the controller maps this to HTTP 404.

### Index lifecycle and concurrency

- `LuceneConfig` constructs an `FSDirectory`, `StandardAnalyzer`, and a singleton
  `IndexWriter` configured with `BM25Similarity` and `CREATE_OR_APPEND`.
- `SearchService` opens an `IndexReader` on startup, refreshes it after committed
  writes, and closes the reader and writer on shutdown.
- A `ReadWriteLock` allows simultaneous search requests while preventing searches
  from racing with updates/deletes and reader refreshes.
- Query parsers and snippet highlighters are created per request because those
  helpers are mutable. Lucene's `IndexSearcher` is shared for reads until the
  reader is refreshed.

This is a straightforward lifecycle for a small demo. A larger production
service could consider Lucene's `SearcherManager` for managed reader refresh and
resource-safe searcher acquisition/release.

## Module map

| Area | Responsibility |
|---|---|
| `api/SearchController` | REST routes, validation boundary, HTTP status/error mapping |
| `service/SearchService` | Index and query operations; Lucene lifecycle; snippets |
| `model/` | API request/response and document data models |
| `config/LuceneConfig` | Filesystem directory, analyzer, writer and BM25 configuration |
| `config/DataInitializer` | Optional startup population of generated demo documents |
| `service/TestDataGenerator` | Deterministic generated corpus for evaluation/load tests |
| `eval/EvaluationRunner` | MRR and Hit@K calculation from query/judgment files |
| `benchmark/BenchmarkRunner` | Concurrent search workload and latency/throughput summary |
| `metrics/MetricsService` | Request counters/timers and search latency metrics |

## API and operations

Run the API locally or with Docker. The root path serves the static browser
interface from Spring Boot. It calls the same REST API for searching, filtering,
pagination, document upserts, and deletes; it has no separate frontend server or
build pipeline. Useful routes:

```text
GET    /api/health
GET    /api/search?q=lucene&page=1&pageSize=10
POST   /api/documents
DELETE /api/documents/{id}
GET    /api/metrics
GET    /actuator/prometheus
```

The UI renders document content as text and only treats Lucene's `<B>` snippet
markers as formatting, rather than inserting returned document fields as raw
HTML.

### Walk through the browser UI

1. Open `http://localhost:8080/`. The badge shows whether the local index is
   available and how many documents it contains.
2. Search for `lucene indexing performance`. The result cards show matching
   documents ordered by Lucene's BM25 score, plus a highlighted snippet and
   tags. A score is a relative ranking signal for this query, not a probability.
3. Enter a tag such as `lucene` in the tag filter to narrow the results, then
   try another page size and use the page buttons to explore pagination.
4. Add a document with a unique ID, title, body, and comma-separated tags.
   Search for a phrase from its title or body to see it indexed. Saving another
   document with the same ID replaces it.
5. Use **Delete** on a result to remove it from the index. This changes the
   persistent local index; the demo has no undo or authentication.

This is a small browser client for learning and demonstration, not a separate
search backend. Search and document actions call the same `/api/search` and
`/api/documents` endpoints that can also be exercised with `curl`.

In the monitoring Compose profile, Prometheus scrapes
`http://search-service:8080/actuator/prometheus`. Grafana is started as a UI,
but the repository does not provision a dashboard or data source; add a
Prometheus data source in Grafana with URL `http://prometheus:9090`.

Start the full local stack:

```bash
docker compose --profile monitoring up --build -d
docker compose --profile monitoring ps
```

Stop it:

```bash
docker compose --profile monitoring down
```

## Tests and evaluation: what can be claimed

The service and controller test suite was verified at **33 passing tests** in
the current working copy. It covers core indexing, update/delete, search,
filtering, pagination, API validation, snippets, persistence-related behavior,
and concurrent searches. The persistence test does not restart a separate
application process, so describe it as committed index visibility/reopen
behavior, not a fully proven restart test.

The repository includes 50 query strings and a judgment file, and an evaluation
runner intended to report MRR and Hit@1/5/10. The corpus is generated (up to 200
documents), not hand-authored. Treat judgments as a project evaluation fixture;
do not call them human-reviewed unless they have actually been reviewed.

The README's former MRR/Hit@K and throughput/P95 values were examples, not
verified measurements. Run the evaluation and benchmark yourself before using
numeric claims. Record the exact command, runtime, CPU/memory, and corpus size.
The benchmark is local and synthetic; results are observations, not promises
about real-world workloads.

## Interview-ready explanations

### 30-second version

> I built a Java and Spring Boot search API backed by Apache Lucene. It supports
> document upserts and deletes, BM25-ranked text search across title and body,
> title boosting, tag filtering, pagination, and highlighted snippets. I kept
> Lucene behind a service layer, added validation and consistent API errors,
> and used a read/write lock with committed index refreshes for concurrent
> access. I also added health/metrics endpoints, Docker Compose monitoring, and
> a 33-test service/API suite. It is a single-process local-index demo, and I
> only report benchmark/relevance metrics after measuring them.

### Two-minute version

> The goal was to build a compact search backend that makes the retrieval
> pipeline concrete without adding distributed infrastructure. The API accepts
> documents and sends search requests through a service boundary, so controllers
> don't depend on Lucene classes. For indexing, I store IDs and tags as exact
> terms and analyze title/body text with StandardAnalyzer. Writes go through one
> IndexWriter, are committed, and then refresh the reader used by searches.
>
> For retrieval, I parse a query across title and body and boost title matches,
> then apply tag constraints as exact filters. Lucene BM25 provides ranking.
> The response contains scores and a short highlighted snippet, plus normal
> pagination metadata. Since query parsers and highlighters are mutable, I
> create them per request. A read/write lock lets search requests share the
> current searcher while writes and refreshes are exclusive.
>
> I added request validation, consistent error responses, logs with operation
> IDs, health and metrics endpoints, and Docker Compose wiring for Prometheus
> and Grafana. The tests exercise the main service and API paths, including
> concurrency. The next evidence step is to run the relevance evaluation and
> benchmark on a documented machine and report only those observed results.
> The scope is deliberately one local index in one process, not multi-tenant
> isolation or distributed search.

## Likely follow-up questions

### Why Lucene and BM25?

Lucene provides a mature embedded inverted-index engine and lets the project
demonstrate analyzers, term fields, query parsing, scoring, and index lifecycle
directly. BM25 is the configured relevance model and is a sensible lexical
retrieval baseline. The score is useful for ranking within a query; it should
not be interpreted as a calibrated probability of relevance.

### Why boost title matches?

Titles are usually concise descriptions of a document's topic, so a title match
can be a stronger relevance signal than a body match. The current implementation
uses a 2x title boost. That is a heuristic configuration, not a measured
improvement until the evaluation is run with a sound judgment set and compared
against an unboosted baseline.

### How are tags filtered?

Each tag is indexed as an exact `StringField`; the service adds exact term
clauses for supplied tags. The current query builder combines multiple
requested tags with MUST, so all requested tags must match.

### How does persistence work?

The service uses `FSDirectory` at a configurable local path and commits each
write before refreshing its searcher. That supports persistence on disk, but
the strongest proof would be an automated test that stops and recreates the
application against the same directory and then retrieves the document.

### What does the lock protect?

Searches use the read lock; writes, commits, deletes, and reader refresh use the
write lock. This prevents a write from closing/replacing the reader while a
search is using it. It is intentionally simple and can serialize write activity.

### What does Prometheus/Grafana show?

Micrometer exports JVM and HTTP metrics as well as custom counters/timers.
Prometheus scrapes `/actuator/prometheus`; Grafana queries Prometheus to display
panels over time. Prometheus stores time series, Grafana visualizes them. An
empty graph may mean the query has no recent matching samples, not necessarily
that the service is down. Check Prometheus **Status → Targets** and `up` first.

### What are the limitations?

- One process and one local index; no distributed indexing, sharding, or
  per-customer index isolation.
- No authentication or authorization; not suitable as-is for exposed production
  data.
- Small generated corpus and limited query judgments; not representative of
  real workloads.
- Evaluation and benchmark numbers must be generated and independently checked
  before they become resume claims.
- No provisioned Grafana dashboard; a data source and panels are configured
  manually.
- Restart persistence deserves a dedicated process-restart test.

## Resume bullets

Use these implementation claims now; add numeric performance/relevance metrics
only after reproducing them:

- Built a Java 17/Spring Boot REST search service using Apache Lucene, with
  BM25-ranked title/body retrieval, title boosting, tag filters, pagination,
  snippets, and document upsert/delete operations.
- Added local filesystem index persistence, request validation, consistent API
  error handling, health and Prometheus metrics endpoints; verified with 33
  passing service and API tests.
- Built a lightweight browser UI served by Spring Boot for search, tag filtering,
  pagination, and document create/update/delete workflows.
- Packaged the single-process service with Docker Compose and added a monitoring
  profile with Prometheus/Grafana for request, latency, and JVM metrics.

Do not claim index-per-customer isolation, hand-authored documents,
human-reviewed judgments, achieved MRR/Hit@K, throughput, P95 latency, Azure
deployment, or production-scale/SLA ownership unless separately implemented and
verified.
