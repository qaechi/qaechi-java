# qaechi-java

Java libraries for [qaechi](https://qaechi.github.io/): the wire contract as records, a client for
the qaechi-parser HTTP API, a transactional outbox that requests parse jobs in the same commit as
your own data, and Spring Boot starters for both.

[한국어](README.ko.md) | [How the modules fit together](https://qaechi.github.io/modules/)

| Module (`io.github.qaechi`) | Depends on | What it is |
|---|---|---|
| `qaechi-contracts` | `jackson-annotations` only | `JobRequest`, `JobMessage`, `ResultEvent`, `Extraction` and the rest of contract v1 as records; topic and header names; `ErrorCodes`. Works with Jackson 2 and Jackson 3 |
| `qaechi-client` | contracts, Jackson 3 | `QaechiClient`: submit a job, wait for it, read the extraction. JDK `HttpClient` on HTTP/1.1 |
| `qaechi-client-spring-boot-starter` | client, Spring Boot 4 | A `QaechiClient` bean from `qaechi.parser.*` properties |
| `qaechi-outbox` | contracts, Jackson 3, JDBC | `Outbox.request(connection, request)`: one INSERT into the outbox table, in your transaction. PostgreSQL and MySQL |
| `qaechi-outbox-spring-boot-starter` | outbox, Spring Boot 4 (spring-kafka optional) | A `QaechiOutbox` bean for `@Transactional` methods, purge of old rows, `@QaechiResultListener` |
| `qaechi-bom` | nothing | The versions of the modules above |

Java 17 or later. Every module has the same version; import the BOM to keep them in step. On
[Maven Central](https://central.sonatype.com/namespace/io.github.qaechi) since 1.0.0; how releases are
made is in [RELEASING.md](RELEASING.md).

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

ID numbers (since 1.3, contract 1.4): `FieldSpec.text("resident_no").asSensitive()` asks the parser
to cover the ID numbers in that value, not only in its quote, before it stores the result
(`900101-1******`; needs the parser's `security` extra). `provenance().masked()` is true when a
quote or value was covered, and `result.security()` reports hidden-text pages, instruction-like
pages and covered numbers by kind. It is null from a parser before 2.16.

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

## Outbox (Enterprise)

When a parse request must never be lost, for example for orders, invoices or contracts, write it
in the same transaction as your own row. A CDC relay sends the committed rows to Kafka, and
the parser workers run them. If the transaction rolls back, there is no request either.

```text
your transaction ──INSERT──▶ qaechi_outbox ──CDC relay─▶ qaechi.parse.jobs ──▶ qaechi-parser worker
                                                                                     │
your @QaechiResultListener ◀──────────────── qaechi.parse.results ◀──────────────────┘
```

```xml
<dependency>
  <groupId>io.github.qaechi</groupId>
  <artifactId>qaechi-outbox-spring-boot-starter</artifactId>
</dependency>
```

```java
@Service
class ContractService {
    private final ContractRepository contracts;
    private final QaechiOutbox outbox;

    ContractService(ContractRepository contracts, QaechiOutbox outbox) {
        this.contracts = contracts;
        this.outbox = outbox;
    }

    @Transactional
    public void upload(Contract c) {
        contracts.save(c);
        c.setParseJobId(outbox.request(JobRequest.builder(c.getDocumentId(), c.getStoragePath(), "contract")
                .field("party", FieldSpec.TEXT)
                .field("amount", FieldSpec.NUMBER)
                .build()));
    }

    // With spring-kafka. Every service needs its own group ID.
    @QaechiResultListener(groupId = "contracts")
    void onResult(ResultEvent event) {
        contracts.findByParseJobId(event.jobId()).ifPresent(c -> c.markParsed(event.resultId(), event.status()));
    }
}
```

- `QaechiOutbox.request` throws `IllegalTransactionStateException` outside a transaction or in a
  read-only one. It writes with plain JDBC on the transaction's connection, so JPA, jOOQ, MyBatis
  and `JdbcClient` all work.
- The job ID is made before the commit (`qo-` and a UUID): keep it with your row to find the result.
  Delivery is at least once; a worker skips a job ID it has already finished, and your listener
  should update by job ID so a repeated event changes nothing.
- A new listener group starts at the earliest result, so results published before the listener
  first joined (a first deploy, a fast first job) are not skipped. Your own
  `spring.kafka.consumer.auto-offset-reset` takes precedence.
- The table: `CREATE TABLE` statements for PostgreSQL and MySQL are in the jar at
  `db/qaechi-outbox/postgresql.sql` and `db/qaechi-outbox/mysql.sql`. Copy them into your Flyway or
  Liquibase migration, or set `qaechi.outbox.initialize-schema=always`.
- A CDC relay on that table carries the rows to Kafka. Setting it up and running it in your
  environment is part of an [enterprise build](https://qaechi.github.io/enterprise/).

| Property | Default | |
|---|---|---|
| `qaechi.outbox.table` | `qaechi_outbox` | Optionally `schema.name` |
| `qaechi.outbox.topic` | `qaechi.parse.jobs` | Where requests are routed (`aggregatetype`) |
| `qaechi.outbox.job-id-prefix` | `qo-` | Give each service its own, for example `qo-contracts-` |
| `qaechi.outbox.dialect` | from the connection | `postgresql` or `mysql` |
| `qaechi.outbox.delete-after-insert` | `false` | Delete each row right after the INSERT; the relay still reads it from the write-ahead log |
| `qaechi.outbox.initialize-schema` | `never` | `always` creates the table at startup |
| `qaechi.outbox.purge.enabled` | `true` | Delete rows older than the retention |
| `qaechi.outbox.purge.retention` | `7d` | |
| `qaechi.outbox.purge.interval` | `1h` | |
| `qaechi.outbox.purge.batch-size` | `1000` | Rows per DELETE |
| `qaechi.outbox.results.topic` | `qaechi.parse.results` | Topic of `@QaechiResultListener` |
| `qaechi.outbox.results.own-only` | `true` | Only events for job IDs with this application's prefix |

With Micrometer the starter counts `qaechi.outbox.requests` (by topic) and `qaechi.outbox.purged`.
With Micrometer Tracing it stores the current span's `traceparent`, which the relay moves to a Kafka
header, so the parse job joins your trace.

Without Spring, use `qaechi-outbox` on a JDBC connection with auto-commit off:

```java
Outbox outbox = Outbox.builder().jobIdPrefix("qo-contracts-").build();
connection.setAutoCommit(false);
saveContract(connection, contract);
String jobId = outbox.request(connection, request);
connection.commit();
```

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

The container tests run the real parser image (`qaechi-parser.image` in `pom.xml`), PostgreSQL,
MySQL and Kafka, and are skipped where Docker is not available (CI fails if they were skipped). Third-party versions are those of the Spring Boot release
in `pom.xml` (`spring-boot.version`); the BOM pins only qaechi modules, so your own Spring Boot BOM
keeps deciding the rest.

## License

Apache-2.0
