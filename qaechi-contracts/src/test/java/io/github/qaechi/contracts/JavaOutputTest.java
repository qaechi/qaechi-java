package io.github.qaechi.contracts;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Java -> Python: messages built in Java are written to {@code target/contract-out/<codec>/}, where
 * {@code scripts/golden.py --verify-java} checks them against the JSON Schemas and the Python models.
 * Here, the two Jackson lines must write the same JSON.
 */
class JavaOutputTest {

    static final Path OUT = Path.of("target/contract-out");
    static final OffsetDateTime AT = OffsetDateTime.of(2026, 12, 1, 8, 0, 0, 0, ZoneOffset.ofHours(9));

    static Map<String, Object> messages() {
        JobRequest request = JobRequest.builder("inv-42", "2026/11/inv-42.pdf", "invoice")
                .field("vendor", FieldSpec.TEXT)
                .field(new FieldSpec("amount", FieldSpec.NUMBER, "total incl. tax"))
                .field("issued", FieldSpec.DATE)
                .lines(true).period("2026-11").sourceKind("scan").requestedBy("erp")
                .build();
        JobRequest minimal = JobRequest.builder("d", "a.pdf", "memo").build();
        Provenance p = new Provenance("inv-42", 0, 1, "ACME");
        Map<String, FieldValue> fields = new LinkedHashMap<>();
        fields.put("vendor", new FieldValue("ACME", 0.97, p));
        fields.put("amount", new FieldValue(1200.5, 0.9,
                new Provenance("inv-42", 3, 2, "1,200.50")));
        fields.put("qty", new FieldValue(3, 0.5, new Provenance("inv-42", null, null, "3 ea")));
        fields.put("issued", FieldValue.missing());
        Extraction extraction = new Extraction("r-7", "j-1", "inv-42", "invoice", Extraction.ROUTE_LLM, null, null,
                fields, List.of(new LineItem("Design", new FieldValue(1000.0, 0.9, p))),
                new FieldValue(1200.5, 0.9, p), Extraction.GROUNDED_NO, new QuoteCheck(4, List.of("fields.qty")),
                false, List.of("note"), Map.of("pages", 2), AT);
        JobRequest web = JobRequest.builder("notice-7", "crawl/www.example.org/3f2a.html", "notice")
                .sourceKind("www.example.org").sourceUrl("https://www.example.org/notice/view?id=7").build();
        Map<String, FieldValue> htmlFields = new LinkedHashMap<>();
        htmlFields.put("deadline", new FieldValue("2027-01-31", 0.92,
                new Provenance("notice-7", 1, 2, "2027-01-31까지", "#apply")));
        Extraction html = new Extraction("r-10", "j-5", "notice-7", "notice", Extraction.ROUTE_LLM, null, null,
                htmlFields, null, null, Extraction.GROUNDED_YES, new QuoteCheck(1, List.of()), false, null,
                Map.of("structuredData", List.of(Map.of("@type", "GovernmentService"))), AT,
                web.sourceUrl());
        Map<String, FieldValue> scanFields = new LinkedHashMap<>();
        scanFields.put("total", new FieldValue(1284330, 0.8,
                new Provenance("inv-42", 1, 2, "합계 1.284.330", null, true)));
        Extraction scan = new Extraction("r-11", "j-6", "inv-42", "invoice", Extraction.ROUTE_LLM, null, null,
                scanFields, null, null, Extraction.GROUNDED_UNKNOWN, new QuoteCheck(1, List.of()), false, null,
                Map.of("ocr", Map.of("engine", "tesseract")), AT);
        JobRequest sensitive = JobRequest.builder("ct-3", "contracts/ct-3.pdf", "contract")
                .field(FieldSpec.text("resident_no").asSensitive()).build();
        Map<String, FieldValue> maskedFields = new LinkedHashMap<>();
        maskedFields.put("resident_no", new FieldValue("900101-1******", 0.9,
                new Provenance("ct-3", 0, 1, "주민등록번호: 900101-1******", null, false, true)));
        Extraction masked = new Extraction("r-12", "j-7", "ct-3", "contract", Extraction.ROUTE_LLM, null, null,
                maskedFields, null, null, Extraction.GROUNDED_UNKNOWN, new QuoteCheck(1, List.of()), false, null,
                null, AT, null, new SecurityReport(List.of(2), List.of(), Map.of(), Map.of("rrn", 1)));
        Extraction stub = new Extraction("r-9", null, "d", "memo", Extraction.ROUTE_STUB, null, null, null, null,
                null, null, null, true, null, null, AT);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("job-request/full", request);
        out.put("job-request/minimal", minimal);
        out.put("job-request/web", web);
        out.put("job-message/single", JobMessage.of("j-1", request));
        out.put("job-message/batch-run", JobMessage.of("qb-r1-1-a1", minimal, "r1"));
        out.put("result-event/succeeded", new ResultEvent(null, "j-1", "inv-42", "invoice", ResultEvent.SUCCEEDED,
                "r-7", Extraction.ROUTE_LLM, Extraction.GROUNDED_YES, null, null, "r1", 1, AT));
        out.put("result-event/failed", new ResultEvent(Contract.SPEC_VERSION, "j-3", "d", "memo", ResultEvent.FAILED,
                null, null, null, "timed out", ErrorCodes.TIMEOUT, null, 2, AT));
        out.put("extraction/llm", extraction);
        out.put("extraction/stub", stub);
        out.put("extraction/html", html);
        out.put("extraction/scan", scan);
        out.put("job-request/sensitive", sensitive);
        out.put("extraction/masked", masked);
        return out;
    }

    static List<Codec> codecs() {
        return List.of(Codec.JACKSON2, Codec.JACKSON3);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("codecs")
    void writeForPython(Codec codec) throws Exception {
        for (var entry : messages().entrySet()) {
            Path file = OUT.resolve(codec.name()).resolve(entry.getKey() + ".json");
            Files.createDirectories(file.getParent());
            String json = codec.write(entry.getValue());
            Files.writeString(file, json, StandardCharsets.UTF_8);
            assertEquals(entry.getValue(), codec.read(json, entry.getValue().getClass()), entry.getKey());
        }
    }

    @Test
    void bothJacksonLinesWriteTheSameJson() throws Exception {
        for (var entry : messages().entrySet()) {
            assertEquals(Json.normal(Codec.JACKSON2.write(entry.getValue())),
                    Json.normal(Codec.JACKSON3.write(entry.getValue())), entry.getKey());
        }
    }
}
