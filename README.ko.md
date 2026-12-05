# qaechi-java

[qaechi](https://qaechi.github.io/ko/)용 Java 라이브러리입니다. 연동 계약을 record로 제공하고,
qaechi-parser HTTP API 클라이언트와 그 클라이언트를 빈으로 등록하는 Spring Boot starter를 담고 있습니다.

[English](README.md) | [모듈 구성](https://qaechi.github.io/ko/modules/)

| 모듈 (`io.github.qaechi`) | 의존 | 내용 |
|---|---|---|
| `qaechi-contracts` | `jackson-annotations`만 | `JobRequest`, `JobMessage`, `ResultEvent`, `Extraction` 등 계약 v1 record, 토픽과 헤더 이름, `ErrorCodes`. Jackson 2와 Jackson 3 모두에서 동작합니다 |
| `qaechi-client` | contracts, Jackson 3 | `QaechiClient`: 작업 제출, 완료 대기, 추출 결과 조회. JDK `HttpClient`를 HTTP/1.1로 사용합니다 |
| `qaechi-client-spring-boot-starter` | client, Spring Boot 4 | `qaechi.parser.*` 속성으로 `QaechiClient` 빈을 등록합니다 |
| `qaechi-bom` | 없음 | 위 모듈들의 버전을 고정합니다 |

Java 17 이상에서 동작합니다. 모든 모듈은 같은 버전을 쓰므로 BOM을 import해 함께 맞추십시오. 아직 Maven
Central에는 배포되지 않았으며 첫 릴리스는 1.0.0입니다.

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

클라이언트의 컨테이너 테스트는 실제 parser 이미지(`pom.xml`의 `qaechi-parser.image`)를 기동하며, Docker가
없는 환경에서는 건너뜁니다. 외부 라이브러리 버전은 `pom.xml`에 지정한 Spring Boot 릴리스(`spring-boot.version`)를
따릅니다. BOM은 qaechi 모듈만 고정하므로 나머지 버전은 애플리케이션의 Spring Boot BOM이 정합니다.

## 라이선스

Apache-2.0
