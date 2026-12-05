# qaechi-java

Java libraries for [qaechi](https://qaechi.github.io/): the wire contract as records, a client for
the qaechi-parser HTTP API, and a Spring Boot starter that gives you that client as a bean.

[한국어](README.ko.md) | [How the modules fit together](https://qaechi.github.io/modules/)

| Module (`io.github.qaechi`) | Depends on | What it is |
|---|---|---|
| `qaechi-contracts` | `jackson-annotations` only | `JobRequest`, `JobMessage`, `ResultEvent`, `Extraction` and the rest of contract v1 as records; topic and header names; `ErrorCodes`. Works with Jackson 2 and Jackson 3 |
| `qaechi-client` | contracts, Jackson 3 | `QaechiClient`: submit a job, wait for it, read the extraction. JDK `HttpClient` on HTTP/1.1 |
| `qaechi-client-spring-boot-starter` | client, Spring Boot 4 | A `QaechiClient` bean from `qaechi.parser.*` properties |
| `qaechi-bom` | nothing | The versions of the modules above |

Java 17 or later. Every module has the same version; import the BOM to keep them in step. Not yet on
Maven Central: the first release is 1.0.0.

## Spring Boot

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>io.github.qaechi</groupId>
      <artifactId>qaechi-bom</artifactId>
      <version>1.0.0</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>

<dependencies>
  <dependency>
    <groupId>io.github.qaechi</groupId>
    <artifactId>qaechi-client-spring-boot-starter</artifactId>
  </dependency>
</dependencies>
```

```properties
qaechi.parser.url=http://127.0.0.1:3100
qaechi.parser.token=${QAECHI_INTERNAL_TOKEN}
```

```java
@Service
class InvoiceService {
    private final QaechiClient qaechi;

    InvoiceService(QaechiClient qaechi) {
        this.qaechi = qaechi;
    }

    BigDecimal amount(String id, String path) {
        Extraction result = qaechi.extract(JobRequest.builder(id, path, "invoice")
                .field("vendor", FieldSpec.TEXT)
                .field("amount", FieldSpec.NUMBER)
                .build());
        // A proposal with evidence: accept only what was found in the document.
        return result.verified("amount") ? result.field("amount").orElseThrow().asNumber() : null;
    }
}
```

| Property | Default | |
|---|---|---|
| `qaechi.parser.url` | `http://127.0.0.1:3100` | Where the parser listens |
| `qaechi.parser.token` | none | `QAECHI_INTERNAL_TOKEN` of the parser. Without it there is no bean |
| `qaechi.parser.connect-timeout` | `10s` | |
| `qaechi.parser.request-timeout` | `30s` | One request |
| `qaechi.parser.poll-interval` | `500ms` | Between polls while waiting for a job |
| `qaechi.parser.job-timeout` | `10m` | How long `waitFor` and `extract` wait |

Define your own `QaechiClient` bean to replace the auto-configured one, or a
`QaechiClientBuilderCustomizer` to change it (your own `HttpClient` for a proxy or TLS, for example).

## Without Spring

```java
QaechiClient qaechi = QaechiClient.builder(URI.create("http://127.0.0.1:3100"))
        .token(System.getenv("QAECHI_INTERNAL_TOKEN"))
        .build();

Job job = qaechi.submit(request);        // POST /jobs, returns at once
Job done = qaechi.waitFor(job.jobId());  // polls GET /jobs/{id}
Extraction result = qaechi.result(done.resultId());
```

The client is immutable and thread-safe: build one and share it. It always uses its own Jackson 3
mapper, so your application's JSON settings never change what goes to the parser.

| Exception | When | |
|---|---|---|
| `QaechiHttpException` | The parser answered an HTTP error | `status()`, `notFound()`, `unauthorized()`, `retryable()` (429, 502, 503, 504) |
| `QaechiJobFailedException` | The job finished as failed | `errorCode()` (unknown codes count as `internal`), `retryable()` |
| `QaechiTimeoutException` | The job is still running after the job timeout | It may still finish: look it up later with `job(id)` |
| `QaechiException` | The parser cannot be reached, or the answer is not JSON | Base class of the three above |

## Contracts only

`qaechi-contracts` is for code that publishes jobs to Kafka or reads result events itself:

```java
JobMessage message = JobMessage.of(jobId, request);    // key: request.documentId()
producer.send(new ProducerRecord<>(Topics.JOBS, request.documentId(), json.writeValueAsString(message)));

ResultEvent event = json.readValue(record.value(), ResultEvent.class);
if (!event.succeeded() && ErrorCodes.retryable(event.errorCode())) { ... }
```

The records check the limits of the JSON Schema when they are made, ignore fields added in later
minor versions of the contract, and leave nulls out when written. With Jackson 2, register
`jackson-datatype-jsr310` (Spring Boot does it for you); Jackson 3 needs nothing.

## Compatibility with the Python contracts

The JSON is checked both ways against the [qaechi-contracts](https://github.com/qaechi/qaechi-contracts)
release in `qaechi-contracts/src/test/resources/contracts-python.version`:

- **Python to Java**: `scripts/golden.py` writes example messages with the Python models into
  `src/test/resources/golden/python/`, with the JSON Schemas of that release. The Java tests read
  each with Jackson 2 and Jackson 3 and write it back to the same JSON.
- **Java to Python**: the Java tests write messages to `target/contract-out/`. CI validates each
  against the JSON Schemas and reads it with the Python models.

To move to a new qaechi-contracts release, change the version file and run:

```bash
pip install "qaechi-contracts==$(cat qaechi-contracts/src/test/resources/contracts-python.version)" jsonschema
python scripts/golden.py
./mvnw verify
python scripts/golden.py --verify-java
```

## Build

```bash
./mvnw verify                       # JDK 17 or later
./mvnw verify -Prelease-artifacts   # also the sources and javadoc jars
```

The client's container test runs the real parser image (`qaechi-parser.image` in `pom.xml`) and is
skipped where Docker is not available. Third-party versions are those of the Spring Boot release
in `pom.xml` (`spring-boot.version`); the BOM pins only qaechi modules, so your own Spring Boot BOM
keeps deciding the rest.

## License

Apache-2.0
