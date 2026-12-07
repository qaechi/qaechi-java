package io.github.qaechi.contracts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import java.util.ArrayList;
import java.util.List;

/**
 * What to parse. The body of {@code POST /jobs}, and the {@code request} of a {@link JobMessage}.
 *
 * @param documentId  your ID for the document, 1 to 200 characters; results carry it back
 * @param source      path relative to the parser's configured source (folder, URL or S3 prefix)
 * @param docType     document type, for example {@code invoice}, 1 to 64 characters
 * @param fields      fields to extract, at most 50
 * @param lines       also extract line items and a total
 * @param period      optional reporting period, at most 32 characters
 * @param sourceKind  optional hint for parser plugins, at most 64 characters
 * @param requestedBy for audit only; the parser does not authorize users. At most 200 characters
 * @param sourceUrl   where the source was published, returned in the result for links; the parser
 *                    never fetches it. At most 2000 characters. Since 1.1 (contract 1.2)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record JobRequest(String documentId, String source, String docType, List<FieldSpec> fields,
                         @JsonSetter(nulls = Nulls.AS_EMPTY) boolean lines, String period, String sourceKind, String requestedBy,
                         String sourceUrl) {

    /** Checks the limits of the JSON Schema. */
    public JobRequest {
        Checks.required("documentId", documentId, 200);
        Checks.required("source", source, 1000);
        Checks.required("docType", docType, 64);
        fields = fields == null ? List.of() : List.copyOf(fields);
        Checks.maxItems("fields", fields, 50);
        Checks.max("period", period, 32);
        Checks.max("sourceKind", sourceKind, 64);
        Checks.max("requestedBy", requestedBy, 200);
        Checks.max("sourceUrl", sourceUrl, 2000);
    }

    /**
     * A request without a source URL, as before contract 1.2.
     *
     * @param documentId  your ID for the document
     * @param source      path relative to the parser's configured source
     * @param docType     document type
     * @param fields      fields to extract
     * @param lines       also extract line items and a total
     * @param period      optional reporting period
     * @param sourceKind  optional hint for parser plugins
     * @param requestedBy for audit only
     */
    public JobRequest(String documentId, String source, String docType, List<FieldSpec> fields, boolean lines,
                      String period, String sourceKind, String requestedBy) {
        this(documentId, source, docType, fields, lines, period, sourceKind, requestedBy, null);
    }

    /**
     * Start a request.
     *
     * @param documentId your ID for the document
     * @param source     path relative to the parser's configured source
     * @param docType    document type
     * @return a builder
     */
    public static Builder builder(String documentId, String source, String docType) {
        return new Builder(documentId, source, docType);
    }

    /** Builds a {@link JobRequest}; {@link #build()} validates it. */
    public static final class Builder {
        private final String documentId;
        private final String source;
        private final String docType;
        private final List<FieldSpec> fields = new ArrayList<>();
        private boolean lines;
        private String period;
        private String sourceKind;
        private String requestedBy;
        private String sourceUrl;

        private Builder(String documentId, String source, String docType) {
            this.documentId = documentId;
            this.source = source;
            this.docType = docType;
        }

        /**
         * Add a field.
         *
         * @param field the field
         * @return this builder
         */
        public Builder field(FieldSpec field) {
            fields.add(field);
            return this;
        }

        /**
         * Add a field of the given kind.
         *
         * @param name the field name
         * @param kind {@link FieldSpec#TEXT}, {@link FieldSpec#INTEGER}, {@link FieldSpec#NUMBER} or
         *             {@link FieldSpec#DATE}
         * @return this builder
         */
        public Builder field(String name, String kind) {
            return field(FieldSpec.of(name, kind));
        }

        /**
         * Also extract line items and a total.
         *
         * @param lines whether to extract line items
         * @return this builder
         */
        public Builder lines(boolean lines) {
            this.lines = lines;
            return this;
        }

        /**
         * Set the reporting period.
         *
         * @param period the period, for example {@code 2026-11}
         * @return this builder
         */
        public Builder period(String period) {
            this.period = period;
            return this;
        }

        /**
         * Set the hint for parser plugins.
         *
         * @param sourceKind the hint
         * @return this builder
         */
        public Builder sourceKind(String sourceKind) {
            this.sourceKind = sourceKind;
            return this;
        }

        /**
         * Record who asked, for audit.
         *
         * @param requestedBy a user or system name
         * @return this builder
         */
        public Builder requestedBy(String requestedBy) {
            this.requestedBy = requestedBy;
            return this;
        }

        /**
         * Record where the source was published. The parser never fetches it.
         *
         * @param sourceUrl the original URL
         * @return this builder
         */
        public Builder sourceUrl(String sourceUrl) {
            this.sourceUrl = sourceUrl;
            return this;
        }

        /**
         * Validate and build.
         *
         * @return the request
         * @throws IllegalArgumentException when a value is outside the contract's limits
         */
        public JobRequest build() {
            return new JobRequest(documentId, source, docType, fields, lines, period, sourceKind, requestedBy,
                    sourceUrl);
        }
    }
}
