# qaechi-java

[qaechi](https://qaechi.github.io/ko/)용 Java 라이브러리입니다. 연동 계약을 record로 제공하고,
qaechi-parser HTTP API 클라이언트, 업무 데이터와 같은 커밋으로 파싱을 요청하는 transactional outbox, 그리고
둘 각각의 Spring Boot starter를 담고 있습니다.

[English](README.md) | [모듈 구성](https://qaechi.github.io/ko/modules/)

| 모듈 (`io.github.qaechi`) | 의존 | 내용 |
|---|---|---|
| `qaechi-contracts` | `jackson-annotations`만 | `JobRequest`, `JobMessage`, `ResultEvent`, `Extraction` 등 계약 v1 record, 토픽과 헤더 이름, `ErrorCodes`. Jackson 2와 Jackson 3 모두에서 동작합니다 |
| `qaechi-client` | contracts, Jackson 3 | `QaechiClient`: 작업 제출, 완료 대기, 추출 결과 조회. JDK `HttpClient`를 HTTP/1.1로 사용합니다 |
| `qaechi-client-spring-boot-starter` | client, Spring Boot 4 | `qaechi.parser.*` 속성으로 `QaechiClient` 빈을 등록합니다 |
| `qaechi-outbox` | contracts, Jackson 3, JDBC | `Outbox.request(connection, request)`: 호출한 쪽의 트랜잭션 안에서 outbox 테이블에 INSERT 한 번. PostgreSQL과 MySQL을 지원합니다 |
| `qaechi-outbox-spring-boot-starter` | outbox, Spring Boot 4 (spring-kafka 선택) | `@Transactional` 메서드에서 쓰는 `QaechiOutbox` 빈, 오래된 행 정리, `@QaechiResultListener` |
| `qaechi-bom` | 없음 | 위 모듈들의 버전을 고정합니다 |

Java 17 이상에서 동작합니다. 모든 모듈은 같은 버전을 쓰므로 BOM을 import해 함께 맞추십시오. 1.0.0부터
[Maven Central](https://central.sonatype.com/namespace/io.github.qaechi)에 배포되며, 릴리스 절차는
[RELEASING.ko.md](RELEASING.ko.md)에 있습니다.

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
        // 근거가 붙은 제안입니다. 문서에서 확인된 값만 받아들입니다.
        return result.verified("amount") ? result.field("amount").orElseThrow().asNumber() : null;
    }
}
```

| 속성 | 기본값 | |
|---|---|---|
| `qaechi.parser.url` | `http://127.0.0.1:3100` | parser 주소 |
| `qaechi.parser.token` | 없음 | parser의 `QAECHI_INTERNAL_TOKEN`. 없으면 빈을 만들지 않습니다 |
| `qaechi.parser.connect-timeout` | `10s` | |
| `qaechi.parser.request-timeout` | `30s` | 요청 한 번 |
| `qaechi.parser.poll-interval` | `500ms` | 작업 대기 중 조회 간격 |
| `qaechi.parser.job-timeout` | `10m` | `waitFor`와 `extract`가 기다리는 시간 |

자동 구성된 클라이언트를 바꾸려면 직접 `QaechiClient` 빈을 정의하십시오. 일부만 바꾸려면
`QaechiClientBuilderCustomizer`를 쓰십시오(예: 프록시나 TLS용 `HttpClient` 지정).

식별번호(1.3부터, 계약 1.4): `FieldSpec.text("resident_no").asSensitive()`로 요청하면 parser가 결과를 저장하기 전에
인용뿐 아니라 그 값 속 식별번호도 가립니다(`900101-1******`, parser의 `security` extra 필요). 인용이나 값을 가렸으면
`provenance().masked()`가 true입니다. `result.security()`는 숨은 글자가 있던 쪽, 지시문처럼 보이는 줄이 있던 쪽,
종류별로 가린 번호 수를 알려 줍니다. 2.16 이전 parser의 결과에서는 null입니다.

## Spring 없이

```java
QaechiClient qaechi = QaechiClient.builder(URI.create("http://127.0.0.1:3100"))
        .token(System.getenv("QAECHI_INTERNAL_TOKEN"))
        .build();

Job job = qaechi.submit(request);        // POST /jobs, 바로 반환
Job done = qaechi.waitFor(job.jobId());  // GET /jobs/{id} 반복 조회
Extraction result = qaechi.result(done.resultId());
```

클라이언트는 불변이며 스레드에 안전하므로 하나를 만들어 공유하십시오. 항상 자체 Jackson 3 mapper를
쓰기 때문에 애플리케이션의 JSON 설정이 parser로 보내는 내용을 바꾸지 않습니다.

| 예외 | 발생 시점 | |
|---|---|---|
| `QaechiHttpException` | parser가 HTTP 오류로 응답 | `status()`, `notFound()`, `unauthorized()`, `retryable()`(429, 502, 503, 504) |
| `QaechiJobFailedException` | 작업이 실패로 끝남 | `errorCode()`(모르는 코드는 `internal`로 취급), `retryable()` |
| `QaechiTimeoutException` | 작업 제한 시간이 지나도 실행 중 | 나중에 끝날 수 있으므로 `job(id)`로 다시 조회하십시오 |
| `QaechiException` | parser에 연결할 수 없거나 응답이 JSON이 아님 | 위 세 예외의 상위 클래스 |

## Outbox (Enterprise)

주문, 청구, 계약처럼 파싱 요청이 사라지면 안 되는 업무에서는 업무 행과 같은 트랜잭션으로 요청을 기록하십시오.
커밋된 행은 CDC relay가 Kafka로 보내고 parser worker가 실행합니다. 트랜잭션이 롤백되면 요청도 남지 않습니다.

```text
업무 트랜잭션 ──INSERT──▶ qaechi_outbox ──CDC relay─▶ qaechi.parse.jobs ──▶ qaechi-parser worker
                                                                                  │
@QaechiResultListener ◀───────────────── qaechi.parse.results ◀───────────────────┘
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

    // spring-kafka가 있을 때. 서비스마다 고유한 group ID가 필요합니다.
    @QaechiResultListener(groupId = "contracts")
    void onResult(ResultEvent event) {
        contracts.findByParseJobId(event.jobId()).ifPresent(c -> c.markParsed(event.resultId(), event.status()));
    }
}
```

- `QaechiOutbox.request`는 트랜잭션 밖이나 읽기 전용 트랜잭션에서 호출하면 `IllegalTransactionStateException`을
  던집니다. 트랜잭션의 연결에 일반 JDBC로 쓰므로 JPA, jOOQ, MyBatis, `JdbcClient` 모두에서 동작합니다.
- 작업 ID(`qo-`와 UUID)는 커밋 전에 만들어집니다. 업무 행에 함께 저장하면 결과를 바로 연결할 수 있습니다. 전달은
  최소 한 번(at-least-once)이며, worker는 이미 끝낸 작업 ID를 건너뜁니다. 리스너도 작업 ID 기준으로 갱신해 같은
  이벤트가 다시 와도 결과가 바뀌지 않게 하십시오.
- 새 리스너 그룹은 가장 오래된 결과부터 읽습니다. 리스너가 그룹에 처음 합류하기 전에 발행된 결과(첫 배포, 빨리 끝난
  첫 작업)도 놓치지 않습니다. `spring.kafka.consumer.auto-offset-reset`을 직접 지정하면 그 값이 우선합니다.
- 테이블: PostgreSQL과 MySQL용 `CREATE TABLE` 문이 jar의 `db/qaechi-outbox/postgresql.sql`,
  `db/qaechi-outbox/mysql.sql`에 있습니다. Flyway나 Liquibase 마이그레이션에 복사하거나
  `qaechi.outbox.initialize-schema=always`로 설정하십시오.
- 이 테이블에 CDC relay를 붙여 행을 Kafka로 보냅니다. 고객사 환경에 맞춘 구성과 운영은
  [엔터프라이즈 구축](https://qaechi.github.io/ko/enterprise/)에서 함께 진행합니다.

| 속성 | 기본값 | |
|---|---|---|
| `qaechi.outbox.table` | `qaechi_outbox` | `schema.name` 형식도 가능 |
| `qaechi.outbox.topic` | `qaechi.parse.jobs` | 요청을 보낼 토픽(`aggregatetype`) |
| `qaechi.outbox.job-id-prefix` | `qo-` | 서비스마다 다르게 지정하십시오(예: `qo-contracts-`) |
| `qaechi.outbox.dialect` | 연결에서 판별 | `postgresql` 또는 `mysql` |
| `qaechi.outbox.delete-after-insert` | `false` | INSERT 직후 같은 트랜잭션에서 삭제. 릴레이는 WAL에서 읽으므로 그대로 동작합니다 |
| `qaechi.outbox.initialize-schema` | `never` | `always`면 기동 시 테이블 생성 |
| `qaechi.outbox.purge.enabled` | `true` | 보관 기간이 지난 행 삭제 |
| `qaechi.outbox.purge.retention` | `7d` | |
| `qaechi.outbox.purge.interval` | `1h` | |
| `qaechi.outbox.purge.batch-size` | `1000` | DELETE 한 번에 지우는 행 수 |
| `qaechi.outbox.results.topic` | `qaechi.parse.results` | `@QaechiResultListener`의 토픽 |
| `qaechi.outbox.results.own-only` | `true` | 이 애플리케이션의 접두어를 가진 작업 ID의 이벤트만 전달 |

Micrometer가 있으면 `qaechi.outbox.requests`(토픽별)와 `qaechi.outbox.purged`를 집계합니다. Micrometer Tracing이
있으면 현재 span의 `traceparent`를 저장하고, relay가 이를 Kafka 헤더로 옮겨 파싱 작업이 같은 trace에 이어집니다.

Spring 없이 쓸 때는 자동 커밋을 끈 JDBC 연결에 `qaechi-outbox`를 쓰십시오.

```java
Outbox outbox = Outbox.builder().jobIdPrefix("qo-contracts-").build();
connection.setAutoCommit(false);
saveContract(connection, contract);
String jobId = outbox.request(connection, request);
connection.commit();
```

## contracts만 쓰기

Kafka에 작업을 직접 발행하거나 결과 이벤트를 직접 읽는 코드에는 `qaechi-contracts`만 있으면 됩니다.

```java
JobMessage message = JobMessage.of(jobId, request);    // key: request.documentId()
producer.send(new ProducerRecord<>(Topics.JOBS, request.documentId(), json.writeValueAsString(message)));

ResultEvent event = json.readValue(record.value(), ResultEvent.class);
if (!event.succeeded() && ErrorCodes.retryable(event.errorCode())) { ... }
```

record는 만들 때 JSON Schema의 제한을 확인하고, 계약의 이후 minor 버전에 추가된 필드는 무시하며, 쓸 때 null을
생략합니다. Jackson 2에서는 `jackson-datatype-jsr310`을 등록하십시오(Spring Boot는 자동으로 등록합니다).
Jackson 3은 추가 설정이 필요 없습니다.

## Python contracts와의 호환

JSON은 `qaechi-contracts/src/test/resources/contracts-python.version`에 고정한
[qaechi-contracts](https://github.com/qaechi/qaechi-contracts) 릴리스와 양방향으로 검증합니다.

- **Python에서 Java로**: `scripts/golden.py`가 Python 모델로 예시 메시지를 `src/test/resources/golden/python/`에
  쓰고, 그 릴리스의 JSON Schema도 함께 복사합니다. Java 테스트는 각 파일을 Jackson 2와 Jackson 3으로 읽어
  같은 JSON으로 다시 쓰는지 확인합니다.
- **Java에서 Python으로**: Java 테스트가 메시지를 `target/contract-out/`에 씁니다. CI가 각 파일을 JSON
  Schema로 검증하고 Python 모델로 읽어 봅니다.

새 qaechi-contracts 릴리스로 올릴 때는 버전 파일을 바꾸고 다음을 실행하십시오.

```bash
pip install "qaechi-contracts==$(cat qaechi-contracts/src/test/resources/contracts-python.version)" jsonschema
python scripts/golden.py
./mvnw verify
python scripts/golden.py --verify-java
```

## 빌드

```bash
./mvnw verify                       # JDK 17 이상
./mvnw verify -Prelease-artifacts   # sources, javadoc jar까지
```

컨테이너 테스트는 실제 parser 이미지(`pom.xml`의 `qaechi-parser.image`), PostgreSQL, MySQL, Kafka를 기동하며,
Docker가 없는 환경에서는 건너뜁니다(CI에서는 건너뛰면 실패합니다). 외부 라이브러리 버전은 `pom.xml`에 지정한 Spring Boot 릴리스(`spring-boot.version`)를
따릅니다. BOM은 qaechi 모듈만 고정하므로 나머지 버전은 애플리케이션의 Spring Boot BOM이 정합니다.

## 라이선스

Apache-2.0
