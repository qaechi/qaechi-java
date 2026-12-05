package io.github.qaechi.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.qaechi.contracts.Extraction;
import io.github.qaechi.contracts.FieldSpec;
import io.github.qaechi.contracts.JobRequest;
import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Against the real parser image ({@code qaechi-parser.image} in the parent POM). With no source
 * configured the parser answers stub results, which is enough to check the whole API. Skipped
 * where Docker is not available.
 */
@Testcontainers(disabledWithoutDocker = true)
class QaechiParserContainerTest {

    static final String TOKEN = "it-token";

    @Container
    static final GenericContainer<?> PARSER = new GenericContainer<>(
            DockerImageName.parse(System.getProperty("qaechi.parser.image", "ghcr.io/qaechi/parser:2.6.2")))
            .withEnv("QAECHI_INTERNAL_TOKEN", TOKEN)
            .withExposedPorts(3100)
            .waitingFor(Wait.forHttp("/health").forStatusCode(200))
            .withStartupTimeout(Duration.ofMinutes(2));

    static QaechiClient client(String token) {
        return QaechiClient.builder(URI.create("http://" + PARSER.getHost() + ":" + PARSER.getMappedPort(3100)))
                .token(token).pollInterval(Duration.ofMillis(100)).jobTimeout(Duration.ofSeconds(60)).build();
    }

    @Test
    void extractAgainstTheRealParser() {
        QaechiClient qaechi = client(TOKEN);
        assertEquals("ok", qaechi.health().get("status"));

        Extraction e = qaechi.extract(JobRequest.builder("it-1", "invoice.pdf", "invoice")
                .field("vendor", FieldSpec.TEXT).field("amount", FieldSpec.NUMBER).build());
        assertTrue(e.stub());
        assertEquals(Extraction.ROUTE_STUB, e.route());
        assertEquals("it-1", e.documentId());
        assertFalse(e.field("vendor").orElseThrow().isPresent(), "a stub never invents values");
        assertFalse(e.grounded());

        ResultPage page = qaechi.results("it-1", 10, 0);
        assertEquals(1, page.total());
        assertEquals(e.id(), page.items().get(0).id());
        qaechi.parsers();
    }

    @Test
    void errorsFromTheRealParser() {
        assertTrue(assertThrows(QaechiHttpException.class, () -> client("wrong").parsers()).unauthorized());
        assertTrue(assertThrows(QaechiHttpException.class, () -> client(TOKEN).job("missing")).notFound());
        assertTrue(assertThrows(QaechiHttpException.class, () -> client(TOKEN).result("missing")).notFound());
    }
}
