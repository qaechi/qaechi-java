package io.github.qaechi.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.qaechi.contracts.ErrorCodes;
import io.github.qaechi.contracts.Extraction;
import io.github.qaechi.contracts.FieldSpec;
import io.github.qaechi.contracts.JobRequest;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class QaechiClientTest {

    static final JobRequest REQUEST = JobRequest.builder("inv-42", "2026/11/inv-42.pdf", "invoice")
            .field("vendor", FieldSpec.TEXT).field("amount", FieldSpec.NUMBER).lines(true).build();

    FakeParser parser;
    QaechiClient client;
    final List<Duration> sleeps = new ArrayList<>();

    static String job(String id, String status, String extra) {
        return "{\"jobId\": \"" + id + "\", \"status\": \"" + status + "\", \"documentId\": \"inv-42\", "
                + "\"docType\": \"invoice\", \"createdAt\": \"2026-12-01T00:00:00Z\", \"attempts\": 0" + extra + "}";
    }

    static final String RESULT = """
            {"id": "r-1", "jobId": "j-1", "documentId": "inv-42", "docType": "invoice", "route": "llm",
             "fields": {"vendor": {"value": "ACME", "confidence": 0.9,
                                   "provenance": {"documentId": "inv-42", "quote": "ACME", "page": 1}},
                        "amount": {"value": 1200.5, "confidence": 0.8, "provenance": null}},
             "lines": [], "total": null, "groundedness": "yes",
             "quoteCheck": {"checked": 1, "notInSource": []}, "stub": false, "notes": [], "payload": {},
             "createdAt": "2026-12-01T00:00:03.5Z", "addedLater": true}""";

    @BeforeEach
    void start() throws IOException {
        parser = new FakeParser();
        client = QaechiClient.builder(URI.create(parser.url() + "/")).token("secret")
                .pollInterval(Duration.ofMillis(250)).sleeper(sleeps::add).build();
    }

    @AfterEach
    void stop() {
        parser.close();
    }

    @Test
    void extractSubmitsPollsAndReads() {
        parser.on("POST", "/jobs", 202, job("j-1", "queued", ""))
                .on("GET", "/jobs/j-1", 200, job("j-1", "queued", ""))
                .on("GET", "/jobs/j-1", 200, job("j-1", "running", ""))
                .on("GET", "/jobs/j-1", 200, job("j-1", "succeeded", ", \"resultId\": \"r-1\", \"finishedAt\": null"))
                .on("GET", "/results/r-1", 200, RESULT);

        Extraction e = client.extract(REQUEST);

        assertEquals("ACME", e.field("vendor").orElseThrow().asText());
        assertTrue(e.verified("vendor"));
        assertTrue(e.grounded());
        assertEquals(List.of(Duration.ofMillis(250), Duration.ofMillis(250)), sleeps);
        var post = parser.seen.get(0);
        assertEquals("POST", post.method());
        assertEquals("secret", post.header("X-Internal-Token"));
        assertEquals("application/json", post.header("Content-Type"));
        JsonNode body = JsonMapper.builder().build().readTree(post.body());
        assertEquals("inv-42", body.get("documentId").stringValue());
        assertEquals("number", body.get("fields").get(1).get("kind").stringValue());
        assertTrue(body.get("lines").booleanValue());
        assertFalse(body.has("period"), "nulls are left out");
        assertEquals(5, parser.seen.size());
        parser.seen.forEach(s -> assertEquals("secret", s.header("X-Internal-Token")));
    }

    @Test
    void failedJob() {
        parser.on("GET", "/jobs/j-2", 200, job("j-2", "failed",
                ", \"error\": \"source not found: a.pdf\", \"errorCode\": \"source_not_found\""));
        var e = assertThrows(QaechiJobFailedException.class, () -> client.waitFor("j-2"));
        assertEquals(ErrorCodes.SOURCE_NOT_FOUND, e.errorCode());
        assertFalse(e.retryable());
        assertEquals("job j-2 failed (source_not_found): source not found: a.pdf", e.getMessage());

        parser.on("GET", "/jobs/j-3", 200, job("j-3", "failed", ", \"error\": \"boom\""));
        var noCode = assertThrows(QaechiJobFailedException.class, () -> client.waitFor("j-3"));
        assertEquals(ErrorCodes.INTERNAL, noCode.errorCode());
        assertTrue(noCode.retryable());
    }

    @Test
    void timeout() {
        parser.on("GET", "/jobs/j-4", 200, job("j-4", "running", ""));
        var e = assertThrows(QaechiTimeoutException.class, () -> client.waitFor("j-4", Duration.ofMillis(1)));
        assertEquals(Job.RUNNING, e.job().status());
    }

    @Test
    void interruptedWait() {
        parser.on("GET", "/jobs/j-5", 200, job("j-5", "queued", ""));
        QaechiClient interrupting = QaechiClient.builder(parser.url()).token("secret")
                .sleeper(d -> {
                    throw new InterruptedException();
                }).build();
        try {
            assertThrows(QaechiException.class, () -> interrupting.waitFor("j-5"));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void httpErrors() {
        var missing = assertThrows(QaechiHttpException.class, () -> client.job("nope"));
        assertTrue(missing.notFound());
        assertEquals("GET /jobs/nope: HTTP 404: Not Found", missing.getMessage());

        parser.on("GET", "/parsers", 401, "{\"detail\": \"unauthorized\"}");
        var refused = assertThrows(QaechiHttpException.class, () -> client.parsers());
        assertTrue(refused.unauthorized());
        assertEquals("unauthorized", refused.detail());

        parser.on("POST", "/jobs", 422, "{\"detail\": [{\"loc\": [\"body\", \"source\"], \"msg\": \"bad\"}]}");
        var invalid = assertThrows(QaechiHttpException.class, () -> client.submit(REQUEST));
        assertTrue(invalid.detail().contains("\"msg\":\"bad\""), invalid.detail());
        assertFalse(invalid.retryable());

        parser.on("GET", "/results/r-9", 503, "upstream down");
        var busy = assertThrows(QaechiHttpException.class, () -> client.result("r-9"));
        assertTrue(busy.retryable());
        assertEquals("upstream down", busy.detail());
    }

    @Test
    void unreadableResponse() {
        parser.on("GET", "/jobs/j-6", 200, "<html>proxy</html>");
        assertThrows(QaechiException.class, () -> client.job("j-6"));
        parser.on("GET", "/jobs/j-7", 200, "{\"jobId\": \"j-7\"}");
        Job partial = client.job("j-7");
        assertNull(partial.status());
        assertFalse(partial.finished());
    }

    @Test
    void unreachable() throws IOException {
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        QaechiClient down = QaechiClient.builder(URI.create("http://127.0.0.1:" + port)).token("t")
                .connectTimeout(Duration.ofSeconds(2)).build();
        var e = assertThrows(QaechiException.class, down::parsers);
        assertTrue(e.getMessage().contains("not reachable"), e.getMessage());
    }

    @Test
    void idsAreEncoded() {
        parser.on("GET", "/jobs/a%2Fb%20c%3F", 200, job("a/b c?", "queued", ""));
        assertEquals("a/b c?", client.job("a/b c?").jobId());
        assertThrows(IllegalArgumentException.class, () -> client.job(""));
    }

    @Test
    void resultsAndParsersAndHealth() {
        parser.on("GET", "/results", 200, """
                {"items": [{"id": "r-1", "jobId": "j-1", "documentId": "inv 42", "docType": "invoice",
                            "route": "stub", "parser": null, "groundedness": "unknown", "stub": true,
                            "createdAt": "2026-12-01T00:00:00Z"}], "total": 3, "limit": 1, "offset": 0}""")
                .on("GET", "/parsers", 200, """
                [{"name": "csv-statement", "version": "0.4.1", "docTypes": ["statement"],
                  "extensions": [".csv"], "sourceKinds": []}]""")
                .on("GET", "/health", 200, "{\"status\": \"ok\", \"version\": \"2.6.2\", \"queue\": \"inline\"}");

        ResultPage page = client.results("inv 42", 1, 0);
        assertTrue(page.hasMore());
        assertTrue(page.items().get(0).stub());
        assertEquals("limit=1&offset=0&documentId=inv+42", parser.seen.get(0).query());
        assertThrows(IllegalArgumentException.class, () -> client.results(null, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> client.results(null, 201, 0));

        assertEquals(List.of(".csv"), client.parsers().get(0).extensions());
        assertEquals(Map.of("status", "ok", "version", "2.6.2", "queue", "inline"), client.health());
    }

    @Test
    void builder() {
        assertThrows(IllegalStateException.class, () -> QaechiClient.builder(parser.url()).build());
        assertThrows(IllegalStateException.class, () -> QaechiClient.builder(parser.url()).token(" ").build());
        assertThrows(IllegalArgumentException.class, () -> QaechiClient.builder(URI.create("ftp://x")));
        assertThrows(IllegalArgumentException.class, () -> QaechiClient.builder(parser.url()).pollInterval(Duration.ZERO));
        assertEquals(URI.create("http://h:1/base"),
                QaechiClient.builder(URI.create("http://h:1/base/")).token("t").build().baseUrl());
    }
}
