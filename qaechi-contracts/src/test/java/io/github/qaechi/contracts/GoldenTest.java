package io.github.qaechi.contracts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Python -> Java: every golden file written by the pinned Python models reads into the records
 * and writes back to the same JSON, with Jackson 2 and with Jackson 3.
 */
class GoldenTest {

    static final Path GOLDEN = Path.of("src/test/resources/golden/python");
    static final Map<String, Class<?>> TYPES = Map.of(
            "job-request", JobRequest.class,
            "job-message", JobMessage.class,
            "result-event", ResultEvent.class,
            "extraction", Extraction.class);
    static final OffsetDateTime AT = OffsetDateTime.of(2026, 11, 30, 9, 15, 2, 123_456_000, ZoneOffset.UTC);

    static Stream<Arguments> goldens() throws IOException {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(GOLDEN)) {
            files = walk.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        assertEquals(15, files.size(), "golden files; run scripts/golden.py");
        return Stream.of(Codec.JACKSON2, Codec.JACKSON3)
                .flatMap(codec -> files.stream().map(f -> Arguments.of(codec,
                        f.getParent().getFileName() + "/" + f.getFileName())));
    }

    static String golden(String name) throws IOException {
        return Files.readString(GOLDEN.resolve(name), StandardCharsets.UTF_8);
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("goldens")
    void readsAndWritesTheSameJson(Codec codec, String name) throws Exception {
        String json = golden(name);
        Object value = codec.read(json, TYPES.get(name.substring(0, name.indexOf('/'))));
        String back = codec.write(value);
        var expected = Json.normal(json);
        // Fields added later are read past, not kept.
        if (expected instanceof tools.jackson.databind.node.ObjectNode o) {
            o.remove(List.of("addedLater", "priority"));
        }
        assertEquals(expected, Json.normal(back));
        assertEquals(value, codec.read(back, value.getClass()), "round trip");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("codecs")
    void extractionValues(Codec codec) throws Exception {
        Extraction e = codec.read(golden("extraction/llm.json"), Extraction.class);
        assertEquals(List.of("vendor", "po", "amount", "qty", "issued"), List.copyOf(e.fields().keySet()));
        assertEquals("ACME 주식회사", e.field("vendor").orElseThrow().asText());
        assertEquals(new BigDecimal("1200.5"), e.field("amount").orElseThrow().asNumber());
        assertEquals(new BigDecimal("3"), e.field("qty").orElseThrow().asNumber());
        assertFalse(e.field("issued").orElseThrow().isPresent());
        assertTrue(e.field("nope").isEmpty());
        assertTrue(e.verified("vendor"));
        assertFalse(e.verified("po"), "quote not in source");
        assertFalse(e.verified("issued"), "no value");
        assertFalse(e.grounded());
        assertEquals(2, e.lines().size());
        assertEquals("Hosting", e.lines().get(1).label());
        assertEquals(2, e.field("amount").orElseThrow().provenance().page());
        assertEquals(AT.toInstant(), e.createdAt().toInstant());
        assertEquals(Map.of("engine", "x", "dpi", 300), e.payload().get("ocr"));

        Extraction plugin = codec.read(golden("extraction/parser-plugin.json"), Extraction.class);
        assertTrue(plugin.grounded());
        assertEquals("csv-statement", plugin.parser());
        assertEquals(new BigDecimal("-12.75"), plugin.field("balance").orElseThrow().asNumber());

        Extraction stub = codec.read(golden("extraction/stub.json"), Extraction.class);
        assertTrue(stub.stub());
        assertFalse(stub.grounded());
        assertTrue(stub.fields().isEmpty());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("codecs")
    void resultEventValues(Codec codec) throws Exception {
        ResultEvent ok = codec.read(golden("result-event/succeeded.json"), ResultEvent.class);
        assertTrue(ok.succeeded());
        assertEquals("nightly", ok.runId());
        assertEquals("r-7", ok.resultId());
        assertEquals(AT.toInstant(), ok.finishedAt().toInstant());

        ResultEvent failed = codec.read(golden("result-event/failed.json"), ResultEvent.class);
        assertFalse(failed.succeeded());
        assertEquals(ErrorCodes.SOURCE_NOT_FOUND, failed.knownErrorCode());
        assertFalse(ErrorCodes.retryable(failed.errorCode()));

        ResultEvent later = codec.read(golden("result-event/unknown-error-code.json"), ResultEvent.class);
        assertEquals("quota_exhausted", later.errorCode());
        assertEquals(ErrorCodes.INTERNAL, later.knownErrorCode());
        assertTrue(ErrorCodes.retryable(later.errorCode()));
        assertEquals(null, later.finishedAt());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("codecs")
    void jobMessageValues(Codec codec) throws Exception {
        JobMessage single = codec.read(golden("job-message/single.json"), JobMessage.class);
        assertEquals(Contract.SPEC_VERSION, single.specVersion());
        assertEquals(null, single.runId());
        JobRequest r = single.request();
        assertTrue(r.lines());
        assertEquals(5, r.fields().size());
        assertEquals(FieldSpec.NUMBER, r.fields().get(2).kind());
        assertEquals("purchase order", r.fields().get(1).description());
        assertEquals("erp", r.requestedBy());

        JobMessage run = codec.read(golden("job-message/batch-run.json"), JobMessage.class);
        assertEquals("nightly", run.runId());
        assertFalse(run.request().lines());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("codecs")
    void webDocumentValues(Codec codec) throws Exception {
        JobRequest web = codec.read(golden("job-request/web.json"), JobRequest.class);
        assertEquals("https://www.example.org/notice/view?id=7", web.sourceUrl());
        assertEquals(null, codec.read(golden("job-request/minimal.json"), JobRequest.class).sourceUrl());

        Extraction html = codec.read(golden("extraction/html.json"), Extraction.class);
        assertEquals(web.sourceUrl(), html.sourceUrl());
        Provenance deadline = html.field("deadline").orElseThrow().provenance();
        assertEquals("#apply", deadline.locator());
        assertEquals(2, deadline.page());
        assertEquals("body > div:nth-of-type(2) > h2", html.field("office").orElseThrow().provenance().locator());
        Extraction llm = codec.read(golden("extraction/llm.json"), Extraction.class);
        assertEquals(null, llm.sourceUrl());
        assertEquals(null, llm.field("vendor").orElseThrow().provenance().locator());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("codecs")
    void ocrValues(Codec codec) throws Exception {
        Extraction scan = codec.read(golden("extraction/scan.json"), Extraction.class);
        Provenance total = scan.field("total").orElseThrow().provenance();
        assertTrue(total.ocr());
        assertEquals("합계 1.284.330", total.quote());
        assertFalse(scan.field("vendor").orElseThrow().provenance().ocr());
        // Written before contract 1.3: no ocr field (or null), read as false.
        for (String old : List.of("{\"documentId\": \"d\", \"quote\": \"q\", \"page\": 1}",
                "{\"documentId\": \"d\", \"quote\": \"q\", \"ocr\": null}")) {
            assertFalse(codec.read(old, Provenance.class).ocr(), old);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("codecs")
    void securityValues(Codec codec) throws Exception {
        JobRequest request = codec.read(golden("job-request/sensitive.json"), JobRequest.class);
        assertFalse(request.fields().get(0).sensitive());
        assertTrue(request.fields().get(1).sensitive());

        Extraction masked = codec.read(golden("extraction/masked.json"), Extraction.class);
        assertTrue(masked.field("resident_no").orElseThrow().provenance().masked());
        assertEquals("900101-1******", masked.field("resident_no").orElseThrow().asText());
        SecurityReport security = masked.security();
        assertEquals(List.of(2), security.hiddenTextPages());
        assertEquals(List.of(3), security.instructionPages());
        assertEquals(Map.of("brn", 1, "rrn", 1), security.maskedInOutput());
        assertTrue(security.found());

        // Written before contract 1.4: no security, no masked, no sensitive.
        Extraction llm = codec.read(golden("extraction/llm.json"), Extraction.class);
        assertEquals(null, llm.security());
        assertFalse(llm.field("vendor").orElseThrow().provenance().masked());
        assertFalse(codec.read("{\"name\": \"x\", \"sensitive\": null}", FieldSpec.class).sensitive());
        assertFalse(codec.read("{\"name\": \"x\"}", FieldSpec.class).sensitive());
    }

    static Stream<Codec> codecs() {
        return Stream.of(Codec.JACKSON2, Codec.JACKSON3);
    }
}
