# Lucene Search Service

A small, well-tested Java backend search service using Apache Lucene. Demonstrates search fundamentals, backend engineering, relevance evaluation, performance measurement, and operational thinking.

For an interview-oriented architecture walkthrough, request flow, and honest
project explanation, see the [project study guide](docs/project-study-guide.md).

## Architecture

```
┌─────────────────────────────────────────────────────────────┐
│                      HTTP Layer (Spring Boot)               │
│  ┌─────────────┐  ┌─────────────┐  ┌─────────────┐         │
│  │  Documents  │  │   Search    │  │ Health/     │         │
│  │  Controller │  │  Controller │  │ Metrics     │         │
│  └──────┬──────┘  └──────┬──────┘  └──────┬──────┘         │
└─────────┼────────────────┼────────────────┼────────────────┘
          │                │                │
          ▼                ▼                ▼
┌─────────────────────────────────────────────────────────────┐
│                      Service Layer                           │
│  ┌─────────────────────────────────────────────────────┐    │
│  │                  SearchService                       │    │
│  │  • Indexing (upsert, delete)                        │    │
│  │  • Searching (query parsing, BM25 ranking)          │    │
│  │  • Snippet generation (Highlighter)                 │    │
│  │  • Tag filtering                                    │    │
│  │  • Pagination                                       │    │
│  │  • Thread-safe (ReadWriteLock)                      │    │
│  └─────────────────────────────────────────────────────┘    │
└─────────────────────────────────────────────────────────────┘
          │                │                │
          ▼                ▼                ▼
┌─────────────────────────────────────────────────────────────┐
│                      Storage Layer                           │
│  ┌─────────────┐  ┌─────────────┐  ┌─────────────┐         │
│  │   Lucene    │  │  Standard   │  │   BM25      │         │
│  │  Index      │  │  Analyzer   │  │  Similarity │         │
│  │  (FSDirectory)                                    │         │
│  └─────────────┘  └─────────────┘  └─────────────┘         │
└─────────────────────────────────────────────────────────────┘
```

### Module Boundaries

- **API Layer** (`com.lucene.search.api`): REST controllers, request/response DTOs, validation, error handling
- **Service Layer** (`com.lucene.search.service`): Business logic, Lucene operations, thread safety
- **Model Layer** (`com.lucene.search.model`): Data transfer objects, no Lucene dependencies
- **Config Layer** (`com.lucene.search.config`): Spring configuration, Lucene setup
- **Metrics Layer** (`com.lucene.search.metrics`): Request counting, latency tracking, error rates

## Quick Start

### Run with Docker (recommended)

Prerequisite: install and start Docker Desktop. If you already started the app
directly with Java, stop it with `Ctrl+C` first so port 8080 is available.

From the project directory, start the service, Prometheus, and Grafana:

```bash
docker compose --profile monitoring up --build -d
docker compose --profile monitoring ps
```

Open:

- Search UI: [http://localhost:8080](http://localhost:8080)
- Search service: [http://localhost:8080/api/health](http://localhost:8080/api/health)
- Prometheus: [http://localhost:9090](http://localhost:9090)
- Grafana: [http://localhost:3000](http://localhost:3000) (`admin` / `admin` initially)

The built-in UI lets you search, filter by tags, page through BM25-ranked
results, and add/replace or delete documents. It is served by Spring Boot from
`src/main/resources/static/`; it has no separate frontend server or build step.

Grafana requires a Prometheus data source configured with URL
`http://prometheus:9090`. No dashboard is preloaded; see
[Prometheus and Grafana](#prometheus-and-grafana) for setup.

Stop the containers with:

```bash
docker compose --profile monitoring down
```

To run only the search service (without Prometheus or Grafana), use
`docker compose up --build -d`.

### Prerequisites

- Java 17+
- Maven 3.9+

These are only needed if running the application directly rather than in Docker.
On macOS, if `java` reports that no Java runtime can be found, install a JDK and open a new terminal:

```bash
brew install --cask temurin@17
java -version
mvn -version
```

The `mvn clean package` command creates the executable Spring Boot JAR at
`target/lucene-search-service-1.0.0.jar`. Maven may also leave a
`lucene-search-service-1.0.0.jar.original` file; run the JAR without the
`.original` suffix.

### Build and Run

```bash
# Build
mvn clean package

# Run (indexes up to 200 generated evaluation documents on startup)
java -jar target/lucene-search-service-1.0.0.jar

```

### Service Endpoints

| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/` | Browser search UI |
| POST | `/api/documents` | Add or replace a document |
| DELETE | `/api/documents/{id}` | Delete document by ID |
| GET | `/api/search?q=...` | Search with optional filters |
| GET | `/api/health` | Health and index status |
| GET | `/api/metrics` | Request counts, errors, latency |

## API Examples

### Add/Update Document

```bash
curl -X POST http://localhost:8080/api/documents \
  -H "Content-Type: application/json" \
  -d '{
    "id": "doc-001",
    "title": "Lucene Indexing Guide",
    "body": "This guide covers Lucene indexing best practices...",
    "tags": ["lucene", "indexing", "guide"]
  }'
```

### Delete Document

```bash
curl -X DELETE http://localhost:8080/api/documents/doc-001
```

### Search

```bash
# Basic search
curl "http://localhost:8080/api/search?q=lucene+indexing"

# With pagination
curl "http://localhost:8080/api/search?q=lucene&page=1&pageSize=10"

# With tag filter
curl "http://localhost:8080/api/search?q=guide&tags=lucene,indexing"
```

### Search Response

```json
{
  "results": [
    {
      "id": "doc-001",
      "title": "Lucene Indexing Guide",
      "score": 2.45,
      "snippet": "...covers Lucene indexing best practices...",
      "tags": ["lucene", "indexing", "guide"],
      "updatedAt": "2024-01-15T10:30:00Z"
    }
  ],
  "totalHits": 42,
  "page": 1,
  "pageSize": 10,
  "totalPages": 5,
  "queryTimeMs": 3
}
```

### Health Check

```bash
curl http://localhost:8080/api/health
```

Response:
```json
{
  "status": "UP",
  "message": "Index accessible",
  "numDocs": 200,
  "maxDoc": 200
}
```

### Metrics

```bash
curl http://localhost:8080/api/metrics
```

## Document Schema

| Field | Type | Description |
|-------|------|-------------|
| `id` | String | Stable unique identifier (required, max 256 chars) |
| `title` | String | Analyzed searchable text (required, max 512 chars) |
| `body` | String | Analyzed searchable text (required, max 1MB) |
| `tags` | List<String> | Filterable terms (optional) |
| `updatedAt` | Instant | Sortable timestamp (auto-set) |

## Running Tests

```bash
# Unit and integration tests
mvn test

# Run specific test class
mvn test -Dtest=SearchServiceTest

# Run with coverage
mvn test jacoco:report
```

### Test Coverage

- Document indexing and retrieval
- Document update and deletion
- Search ranking and filtering
- Pagination
- Empty results and malformed requests
- Committed index visibility after searcher refresh
- Concurrent searches
- API validation and consistent error responses

## Relevance Evaluation

### Dataset

- **Documents**: Up to 200 generated technical documents about Lucene/search
- **Queries**: 50 representative search queries
- **Judgments**: Relevant document IDs in `eval/judgments.json`

The corpus is generated, not hand-authored. Review the query judgments against
the corpus before describing them as human-reviewed evaluation data.

### Evaluation Metrics

- **MRR (Mean Reciprocal Rank)**: Average of 1/rank of first relevant result
- **Hit@1**: Fraction of queries with relevant result at position 1
- **Hit@5**: Fraction of queries with relevant result in top 5
- **Hit@10**: Fraction of queries with relevant result in top 10

### Run Evaluation

```bash
# Using the JAR
java -jar target/lucene-search-service-1.0.0.jar --eval

# Or with Maven (after building)
mvn spring-boot:run -Dspring-boot.run.arguments=--eval
```

### Example Output Format

```
==========================================
RELEVANCE EVALUATION RESULTS
==========================================
Dataset: 50 queries, 50 judgments
Evaluated: 50 queries
------------------------------------------
MRR (Mean Reciprocal Rank):    <measured value>
Hit@1:                         <measured value>
Hit@5:                         <measured value>
Hit@10:                        <measured value>
------------------------------------------
Per-query details:
------------------------------------------
  q1: RR=<measured value> ...
  ...
==========================================
```

The values previously shown here were illustrative and have not been verified
as results from a completed evaluation run. Run the command above and replace
the placeholders with the actual output before reporting relevance metrics.

### Relevance Improvements Made

1. **Title Boosting**: Title field boosted 2x vs body field in MultiFieldQueryParser
2. **BM25 Similarity**: Default Lucene 9+ BM25 with k1=1.2, b=0.75
3. **Standard Analyzer**: Unicode segmentation, lowercasing, stopword removal

> **Note**: This is a small, curated test set. Results don't generalize to real-world search workloads.

## Performance Benchmark

### Configuration

- **Corpus**: 5,000 generated documents
- **Queries**: 20 representative query patterns
- **Threads**: 4 concurrent threads
- **Duration**: 30 seconds (5s warmup)
- **Hardware/runtime**: Record the machine and Java runtime used for each run

### Run Benchmark

```bash
# Using the JAR
java -jar target/lucene-search-service-1.0.0.jar --benchmark \
  --threads=4 --duration=30 --warmup=5 --corpus=5000

# Custom parameters
java -jar target/lucene-search-service-1.0.0.jar -b -t 8 -d 60 -w 10 -c 10000
```

### Example Output Format

```
==========================================
PERFORMANCE BENCHMARK RESULTS
==========================================
Configuration:
  Corpus size:     5000 documents
  Threads:         4
  Duration:        30 seconds
  Queries:         20 unique queries
------------------------------------------
Results:
  Total requests:  <measured value>
  Total errors:    <measured value>
  Throughput:      <measured value> req/sec
------------------------------------------
Latency (ms):
  Min:             <measured value>
  Avg:             <measured value>
  P50:             <measured value>
  P90:             <measured value>
  P95:             <measured value>
  P99:             <measured value>
  Max:             <measured value>
==========================================
```

No benchmark results are claimed yet. Run the benchmark on the target machine
and record its CPU, memory, OS, Java version, corpus size, and exact command
before reporting throughput or latency. Results are observations, not promises.

## Docker Deployment

### Build Image

```bash
docker build -t lucene-search-service:latest .
```

### Run with Docker Compose

```bash
# With monitoring (Prometheus + Grafana)
docker compose --profile monitoring up --build -d

# Check service and monitor container status
docker compose --profile monitoring ps
curl http://localhost:8080/api/health

# Stop services
docker compose --profile monitoring down
```

### Volumes

- `lucene-index`: Persistent index storage at `/app/data/index`
- `lucene-logs`: Application logs at `/app/logs`

### Health Check

Built-in health check runs every 30s, hitting `/api/health`.

### Prometheus and Grafana

The monitoring Compose profile starts Prometheus and Grafana alongside the
search service. Prometheus scrapes `/actuator/prometheus` from the
`search-service` container every 15 seconds.

1. Open Prometheus at [http://localhost:9090](http://localhost:9090) and check
   **Status → Targets**. The `lucene-search-service` target should be `UP`.
2. Open Grafana at [http://localhost:3000](http://localhost:3000). The default
   local development credentials are `admin` / `admin`; change them if this
   setup is exposed beyond your machine.
3. In Grafana, add a **Prometheus** data source with URL
   `http://prometheus:9090`, then save and test it.
4. Create a dashboard and add panels using the metric browser. Application
   metrics are available at
   [http://localhost:8080/actuator/prometheus](http://localhost:8080/actuator/prometheus);
   request counters and request/search latency timers are recorded there.
   The JSON snapshot at `/api/metrics` is also available for inspection.

No Grafana dashboard is provisioned in this repository yet, so Grafana will
not show a prebuilt dashboard automatically. The `/api/metrics` endpoint is
the application's custom JSON summary; Prometheus scrapes Micrometer metrics
from `/actuator/prometheus`.

## Configuration

### Application Properties (`application.yml`)

```yaml
server:
  port: 8080

lucene:
  index:
    path: ./data/index          # Index directory
    create-if-missing: true     # Auto-create index dir

management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics,prometheus
```

### Environment Variables

| Variable | Default | Description |
|----------|---------|-------------|
| `LUCENE_INDEX_PATH` | `./data/index` | Index storage path |
| `LUCENE_INDEX_CREATE_IF_MISSING` | `true` | Create index dir if missing |
| `SERVER_PORT` | `8080` | HTTP port |
| `JAVA_OPTS` | `-Xms512m -Xmx1g ...` | JVM options |

## Project Structure

```
lucene-search-service/
├── src/
│   ├── main/
│   │   ├── java/com/lucene/search/
│   │   │   ├── api/           # REST controllers
│   │   │   ├── config/        # Spring & Lucene config
│   │   │   ├── eval/          # Evaluation runner
│   │   │   ├── benchmark/     # Benchmark runner
│   │   │   ├── metrics/       # Metrics service
│   │   │   ├── model/         # Data models
│   │   │   ├── service/       # Business logic
│   │   │   └── LuceneSearchApplication.java
│   │   └── resources/
│   │       └── application.yml
│   └── test/
│       └── java/com/lucene/search/
│           ├── SearchServiceTest.java
│           └── api/SearchControllerTest.java
├── eval/
│   ├── queries.json           # 50 evaluation queries
│   └── judgments.json         # Relevance judgments
├── benchmark/                 # Benchmark scripts (future)
├── .github/workflows/ci.yml   # GitHub Actions CI
├── Dockerfile
├── compose.yaml
├── prometheus.yml
├── pom.xml
└── README.md
```

## Limitations

1. **Single-process, single-index**: No distributed indexing or sharding
2. **In-memory index writer**: Not optimized for high-throughput writes
3. **No authentication/authorization**: Add Spring Security for production
4. **No query cache**: Lucene's QueryCache not configured
5. **Fixed analyzer**: StandardAnalyzer only; no per-field or language-specific analyzers
6. **Small evaluation set**: 50 queries, 200 documents - not statistically significant
7. **No SLA guarantees**: Benchmark numbers are observations, not commitments
8. **No backup/restore API**: Index backup requires filesystem-level operations

## Future Improvements

- [ ] Per-field analyzers and custom similarity
- [ ] Query cache and searcher warming
- [ ] Authentication and rate limiting
- [ ] Index backup/restore endpoints
- [ ] Streaming large document support
- [ ] More sophisticated snippet generation
- [ ] Vector search integration (Lucene 9+ KNN)
- [ ] Distributed indexing with segment replication

## License

MIT License - See LICENSE file for details.