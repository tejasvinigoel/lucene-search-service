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

- **Documents**: 200 deterministic, generated Lucene/search documents
- **Queries**: 30 topic queries
- **Judgments**: Documents whose generated title explicitly contains the query
  topic, listed in `eval/judgments.json`

This is a controlled title-retrieval fixture, not a human-reviewed relevance
benchmark. It is intentionally useful for testing whether title boosting
promotes exact topic matches; it does not measure semantic relevance or
generalize to real search workloads.

### Evaluation Metrics

- **MRR (Mean Reciprocal Rank)**: Average of 1/rank of first relevant result
- **Hit@1**: Fraction of queries with relevant result at position 1
- **Hit@5**: Fraction of queries with relevant result in top 5
- **Hit@10**: Fraction of queries with relevant result in top 10

### Run Evaluation

```bash
# Build once
mvn clean package

# Create fresh indexes for both runs; these commands won't touch the demo index.
EVAL_DIR=$(mktemp -d)
java -jar target/lucene-search-service-1.0.0.jar --eval \
  --spring.main.web-application-type=none \
  --lucene.index.path="$EVAL_DIR/no-title-boost" \
  --lucene.search.title-boost=0.0

java -jar target/lucene-search-service-1.0.0.jar --eval \
  --spring.main.web-application-type=none \
  --lucene.index.path="$EVAL_DIR/title-boost-2x" \
  --lucene.search.title-boost=2.0
```

The evaluation runner checks that every query has judgments and every judged
document exists in the index. It fails instead of silently reporting partial or
empty results.

### Measured title-boost comparison

Same generated corpus and query/judgment files; only title boost changed:

| Title boost | MRR | Hit@1 | Hit@5 | Hit@10 |
|---:|---:|---:|---:|---:|
| 0x (baseline) | 0.9667 | 0.9333 | 1.0000 | 1.0000 |
| 2x | 1.0000 | 1.0000 | 1.0000 | 1.0000 |

On this title-explicit fixture, 2x title boosting increased MRR by 0.0333 and
Hit@1 by 0.0667. This is a narrow controlled check of the title-weighting
change—not evidence of a general search-quality gain. The judgments should be
reviewed by people familiar with the corpus before broader relevance claims.

## Performance Benchmark

### Configuration

- **Corpus**: 500 generated documents (measured run)
- **Queries**: 20 representative query patterns
- **Threads**: 4 concurrent threads
- **Duration**: 10 seconds (2s warmup)
- **Runtime**: Java 17.0.21.1, Mac OS X aarch64, 10 available processors, 16 GB RAM
- **Measurement boundary**: Direct in-process `SearchService.search` calls;
  excludes HTTP, Docker, and network overhead

### Run Benchmark

```bash
# Create a fresh index; this workload writes benchmark documents.
BENCHMARK_DIR=$(mktemp -d)
java -jar target/lucene-search-service-1.0.0.jar --benchmark \
  --spring.main.web-application-type=none \
  --lucene.index.path="$BENCHMARK_DIR/index" \
  --lucene.index.auto-populate=false \
  --threads=4 --duration=10 --warmup=2 --corpus=500

# Custom parameters
java -jar target/lucene-search-service-1.0.0.jar -b -t 8 -d 60 -w 10 -c 10000
```

The benchmark uses a fixed-seed query selection, a concurrent start gate, nanosecond
timing, and a warmup phase. Throughput counts all completed attempts (including
errors); latency percentiles include both successes and errors. Indexing uses the
service's per-document upsert/commit path, so the indexing rate is not a bulk-load
rate.

### Observed run

Using the command above on the runtime listed in Configuration:

| Requests | Errors | Throughput | p50 | p95 | p99 |
|---:|---:|---:|---:|---:|---:|
| 139,614 | 0 | 13,961.12 req/s | 0.21 ms | 0.60 ms | 1.05 ms |

The same run indexed 500 documents using the service's single-document commit
path at 50.5 documents/sec (9.909 seconds total).

These are observations from one local synthetic run, not an SLA or prediction
for HTTP traffic, another machine, or a production corpus. Re-run and record
the exact environment when comparing changes.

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
  search:
    title-boost: 2.0             # Relative title field weight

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
| `LUCENE_SEARCH_TITLE_BOOST` | `2.0` | Relative title field weight |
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
│   │       ├── application.yml
│   │       └── static/            # Browser search UI
│   └── test/
│       └── java/com/lucene/search/
│           ├── SearchServiceTest.java
│           ├── api/SearchControllerTest.java
│           ├── benchmark/BenchmarkRunnerTest.java
│           └── eval/EvaluationRunnerTest.java
├── eval/
│   ├── queries.json           # 30 topic queries
│   └── judgments.json         # Relevance judgments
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
6. **Synthetic evaluation set**: 30 title-topic queries over 200 generated documents; not human-reviewed or representative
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