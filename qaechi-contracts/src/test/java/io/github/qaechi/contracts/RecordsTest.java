package io.github.qaechi.contracts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The limits of the JSON Schema, checked when a record is made, and sparse JSON from other producers. */
class RecordsTest {

    @ParameterizedTest
    @ValueSource(strings = {"", "1abc", "has-dash", "a b", "ab$"})
    void badFieldNames(String name) {
        assertThrows(IllegalArgumentException.class, () -> FieldSpec.text(name));
    }

    @Test
    void fieldSpecDefaults() {
        FieldSpec f = new FieldSpec("_x" + "a".repeat(62), null, null);
        assertEquals(FieldSpec.TEXT, f.kind());
        assertEquals("", f.description());
        assertThrows(IllegalArgumentException.class, () -> FieldSpec.text("a".repeat(65)));
        assertThrows(IllegalArgumentException.class, () -> FieldSpec.of("a", "money"));
        assertThrows(IllegalArgumentException.class, () -> new FieldSpec("a", null, "x".repeat(501)));
    }

    @Test
    void jobRequestLimits() {
        assertThrows(IllegalArgumentException.class, () -> JobRequest.builder("", "a", "t").build());
        assertThrows(IllegalArgumentException.class, () -> JobRequest.builder("d", null, "t").build());
        assertThrows(IllegalArgumentException.class, () -> JobRequest.builder("d", "a", "t".repeat(65)).build());
        assertThrows(IllegalArgumentException.class, () -> JobRequest.builder("d".repeat(201), "a", "t").build());
        assertThrows(IllegalArgumentException.class, () -> JobRequest.builder("d", "a", "t").period("p".repeat(33))
                .build());
        JobRequest.Builder many = JobRequest.builder("d", "a", "t");
        for (int i = 0; i < 51; i++) {
            many.field("f" + i, FieldSpec.TEXT);
        }
        assertThrows(IllegalArgumentException.class, many::build);
    }

    @Test
    void collectionsAreCopiedAndReadOnly() {
        List<FieldSpec> fields = new ArrayList<>(List.of(FieldSpec.text("a")));
        JobRequest r = new JobRequest("d", "a", "t", fields, false, null, null, null);
        fields.add(FieldSpec.text("b"));
        assertEquals(1, r.fields().size());
        assertThrows(UnsupportedOperationException.class, () -> r.fields().add(FieldSpec.text("c")));
        assertEquals(List.of(), new JobRequest("d", "a", "t", null, false, null, null, null).fields());
    }

    @Test
    void specVersion() {
        assertEquals("1", new JobMessage(null, "j", JobRequest.builder("d", "a", "t").build(), null).specVersion());
        assertThrows(IllegalArgumentException.class,
                () -> new JobMessage("2", "j", JobRequest.builder("d", "a", "t").build(), null));
        assertThrows(IllegalArgumentException.class,
                () -> JobMessage.of("j", JobRequest.builder("d", "a", "t").build(), ""));
    }

    @Test
    void resultEventStatus() {
        assertThrows(IllegalArgumentException.class, () -> new ResultEvent(null, "j", "d", "t", "running", null, null,
                null, null, null, null, 0, null));
        assertThrows(IllegalArgumentException.class, () -> new ResultEvent(null, "j", "d", "t", "failed", null, null,
                null, null, "x".repeat(65), null, 0, null));
    }

    @Test
    void fieldValues() {
        assertThrows(IllegalArgumentException.class, () -> new FieldValue(true, 0.5, null));
        assertThrows(IllegalArgumentException.class, () -> new FieldValue("x", 1.5, null));
        assertThrows(IllegalArgumentException.class, () -> new FieldValue("x", Double.NaN, null));
        assertThrows(NumberFormatException.class, () -> new FieldValue("abc", 1, null).asNumber());
        assertEquals(null, FieldValue.missing().asNumber());
        assertFalse(FieldValue.missing().isPresent());
    }

    @Test
    void extractionDefaults() {
        Extraction e = new Extraction("r", null, "d", "t", Extraction.ROUTE_STUB, null, null, null, null, null, null,
                null, true, null, null, java.time.OffsetDateTime.now());
        assertEquals(Extraction.GROUNDED_UNKNOWN, e.groundedness());
        assertEquals(0, e.quoteCheck().checked());
        assertEquals(Map.of(), e.payload());
        assertThrows(UnsupportedOperationException.class, () -> e.notes().add("x"));
    }

    @Test
    void errorCodes() {
        assertEquals(9, ErrorCodes.KNOWN.size());
        assertEquals(null, ErrorCodes.normalize(null));
        assertEquals(ErrorCodes.TIMEOUT, ErrorCodes.normalize("timeout"));
        assertEquals(ErrorCodes.INTERNAL, ErrorCodes.normalize("new_one"));
        for (String c : List.of("timeout", "rate_limited", "upstream_error", "internal", "new_one")) {
            assertTrue(ErrorCodes.retryable(c), c);
        }
        for (String c : List.of("source_not_found", "source_too_large", "unsupported_format", "invalid_request",
                "max_attempts")) {
            assertFalse(ErrorCodes.retryable(c), c);
        }
    }

    static List<Codec> codecs() {
        return List.of(Codec.JACKSON2, Codec.JACKSON3);
    }

    /** Other producers may leave out fields that have defaults, or send them as null. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("codecs")
    void sparseJson(Codec codec) throws Exception {
        JobMessage m = codec.read("""
                {"jobId": "j", "request": {"documentId": "d", "source": "a.pdf", "docType": "t",
                 "fields": [{"name": "po"}], "lines": null}}""", JobMessage.class);
        assertEquals("1", m.specVersion());
        assertFalse(m.request().lines());
        assertEquals(FieldSpec.TEXT, m.request().fields().get(0).kind());

        ResultEvent r = codec.read("""
                {"jobId": "j", "documentId": "d", "docType": "t", "status": "failed", "attempts": null}""",
                ResultEvent.class);
        assertEquals(0, r.attempts());

        Extraction e = codec.read("""
                {"id": "r", "documentId": "d", "docType": "t", "route": "llm", "createdAt": "2026-12-01T00:00:00Z",
                 "fields": {"a": {"value": null}}, "stub": null, "quoteCheck": {"checked": 1}}""", Extraction.class);
        assertFalse(e.field("a").orElseThrow().isPresent());
        assertEquals(Collections.emptyList(), e.quoteCheck().notInSource());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("codecs")
    void invalidJsonIsRefused(Codec codec) {
        assertThrows(Exception.class, () -> codec.read("""
                {"jobId": "j", "request": {"documentId": "", "source": "a", "docType": "t"}}""", JobMessage.class));
        assertThrows(Exception.class, () -> codec.read("""
                {"specVersion": "2", "jobId": "j", "request": {"documentId": "d", "source": "a", "docType": "t"}}""",
                JobMessage.class));
    }

    @Test
    void webDocumentFieldsHaveLimitsAndOldConstructorsStay() {
        assertEquals(null, new Provenance("d", null, 1, "q").locator());
        assertEquals("#a", new Provenance("d", null, 1, "q", "#a").locator());
        assertFalse(new Provenance("d", null, 1, "q", "#a").ocr());
        assertFalse(new Provenance("d", null, 1, "q").ocr());
        assertTrue(new Provenance("d", null, 1, "q", null, true).ocr());
        assertThrows(IllegalArgumentException.class, () -> new Provenance("d", null, null, "q", "#".repeat(501)));
        assertEquals(null, new JobRequest("d", "a", "t", null, false, null, null, null).sourceUrl());
        assertThrows(IllegalArgumentException.class,
                () -> JobRequest.builder("d", "a", "t").sourceUrl("h".repeat(2001)).build());
    }

    @Test
    void securityFieldsDefaultAndOldConstructorsStay() {
        assertFalse(new Provenance("d", null, 1, "q", null, true).masked());
        assertTrue(new Provenance("d", null, 1, "q", null, false, true).masked());
        assertFalse(new FieldSpec("x", null, null).sensitive());
        FieldSpec id = FieldSpec.text("resident_no").asSensitive();
        assertTrue(id.sensitive());
        assertEquals(FieldSpec.TEXT, id.kind());
        Extraction e = new Extraction("r", null, "d", "t", Extraction.ROUTE_LLM, null, null, null, null, null,
                null, null, false, null, null, OffsetDateTime.now(), null);
        assertEquals(null, e.security());
        SecurityReport empty = new SecurityReport(null, null, null, null);
        assertEquals(List.of(), empty.hiddenTextPages());
        assertEquals(Map.of(), empty.maskedInOutput());
        assertFalse(empty.found());
    }
}
