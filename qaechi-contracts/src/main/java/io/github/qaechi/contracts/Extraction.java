package io.github.qaechi.contracts;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A proposal with evidence: {@code GET /results/{id}}. Your application decides whether to accept
 * it; a value without verified evidence should go to a person.
 *
 * @param id            result ID
 * @param jobId         the job that produced it
 * @param documentId    the caller's document ID
 * @param docType       document type
 * @param route         {@link #ROUTE_PARSER}, {@link #ROUTE_LLM} or {@link #ROUTE_STUB}
 * @param parser        parser plugin name, when route is parser
 * @param parserVersion its version
 * @param fields        values by field name, in request order
 * @param lines         line items, when requested
 * @param total         total, when requested
 * @param groundedness  {@link #GROUNDED_YES}, {@link #GROUNDED_NO} or {@link #GROUNDED_UNKNOWN}
 * @param quoteCheck    the check of every quote against the source
 * @param stub          true when nothing was read; then there are never real values
 * @param notes         remarks of the pipeline
 * @param payload       extra data of parser plugins
 * @param createdAt     when the result was saved, kept in UTC
 * @param sourceUrl     the request's source URL, as is. Since 1.1 (contract 1.2)
 * @param security      what the parser's security checks found, as pages and counts; null from a
 *                      parser before contract 1.4. Since 1.3 (contract 1.4)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record Extraction(String id, String jobId, String documentId, String docType, String route,
                         String parser, String parserVersion, Map<String, FieldValue> fields,
                         List<LineItem> lines, FieldValue total, String groundedness, QuoteCheck quoteCheck,
                         @JsonSetter(nulls = Nulls.AS_EMPTY) boolean stub, List<String> notes, Map<String, Object> payload,
                         @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime createdAt, String sourceUrl,
                         SecurityReport security) {

    /** Read by a parser plugin. */
    public static final String ROUTE_PARSER = "parser";
    /** Read by the model. */
    public static final String ROUTE_LLM = "llm";
    /** Nothing was read (no source configured). */
    public static final String ROUTE_STUB = "stub";
    /** Every value with a quote was found in the source. */
    public static final String GROUNDED_YES = "yes";
    /** Some quote was not found in the source. */
    public static final String GROUNDED_NO = "no";
    /** Not checked. */
    public static final String GROUNDED_UNKNOWN = "unknown";

    /** Checks the required parts; fills in the defaults. */
    public Extraction {
        Checks.notNull("id", id);
        Checks.notNull("documentId", documentId);
        Checks.notNull("docType", docType);
        Checks.notNull("route", route);
        createdAt = Checks.notNull("createdAt", createdAt).withOffsetSameInstant(ZoneOffset.UTC);
        fields = fields == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(fields));
        lines = lines == null ? List.of() : List.copyOf(lines);
        groundedness = groundedness == null ? GROUNDED_UNKNOWN : groundedness;
        quoteCheck = quoteCheck == null ? new QuoteCheck(0, List.of()) : quoteCheck;
        notes = notes == null ? List.of() : List.copyOf(notes);
        payload = payload == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(payload));
        Checks.max("sourceUrl", sourceUrl, 2000);
    }

    /**
     * A result without a security report, as before contract 1.4.
     *
     * @param id            result ID
     * @param jobId         the job that produced it
     * @param documentId    the caller's document ID
     * @param docType       document type
     * @param route         the route
     * @param parser        parser plugin name
     * @param parserVersion its version
     * @param fields        values by field name
     * @param lines         line items
     * @param total         total
     * @param groundedness  the grade
     * @param quoteCheck    the quote check
     * @param stub          true when nothing was read
     * @param notes         remarks of the pipeline
     * @param payload       extra data of parser plugins
     * @param createdAt     when the result was saved
     * @param sourceUrl     the request's source URL
     */
    public Extraction(String id, String jobId, String documentId, String docType, String route, String parser,
                      String parserVersion, Map<String, FieldValue> fields, List<LineItem> lines, FieldValue total,
                      String groundedness, QuoteCheck quoteCheck, boolean stub, List<String> notes,
                      Map<String, Object> payload, OffsetDateTime createdAt, String sourceUrl) {
        this(id, jobId, documentId, docType, route, parser, parserVersion, fields, lines, total, groundedness,
                quoteCheck, stub, notes, payload, createdAt, sourceUrl, null);
    }

    /**
     * A result without a source URL, as before contract 1.2.
     *
     * @param id            result ID
     * @param jobId         the job that produced it
     * @param documentId    the caller's document ID
     * @param docType       document type
     * @param route         the route
     * @param parser        parser plugin name
     * @param parserVersion its version
     * @param fields        values by field name
     * @param lines         line items
     * @param total         total
     * @param groundedness  the grade
     * @param quoteCheck    the quote check
     * @param stub          true when nothing was read
     * @param notes         remarks of the pipeline
     * @param payload       extra data of parser plugins
     * @param createdAt     when the result was saved
     */
    public Extraction(String id, String jobId, String documentId, String docType, String route, String parser,
                      String parserVersion, Map<String, FieldValue> fields, List<LineItem> lines, FieldValue total,
                      String groundedness, QuoteCheck quoteCheck, boolean stub, List<String> notes,
                      Map<String, Object> payload, OffsetDateTime createdAt) {
        this(id, jobId, documentId, docType, route, parser, parserVersion, fields, lines, total, groundedness,
                quoteCheck, stub, notes, payload, createdAt, null, null);
    }

    /**
     * One field.
     *
     * @param name the field name
     * @return the value, empty when the field was not requested
     */
    public Optional<FieldValue> field(String name) {
        return Optional.ofNullable(fields.get(name));
    }

    /**
     * Whether a field has a value whose quote was found in the source.
     *
     * @param name the field name
     * @return the value is present, has a quote, and is not listed in {@code quoteCheck.notInSource}
     */
    public boolean verified(String name) {
        FieldValue v = fields.get(name);
        return v != null && v.isPresent() && v.provenance() != null
                && !quoteCheck.notInSource().contains("fields." + name);
    }

    /**
     * Whether this result is safe to accept without review: grounded and not a stub.
     *
     * @return groundedness is yes and nothing is a stub
     */
    @JsonIgnore
    public boolean grounded() {
        return !stub && GROUNDED_YES.equals(groundedness);
    }
}
