package io.github.qaechi.client;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import java.time.OffsetDateTime;

/**
 * A result without its values, as {@code GET /results} lists it. Read the values with
 * {@link QaechiClient#result(String)}.
 *
 * @param id           result ID
 * @param jobId        the job that produced it
 * @param documentId   the caller's document ID
 * @param docType      document type
 * @param route        parser, llm or stub
 * @param parser       parser plugin name, when route is parser
 * @param groundedness yes, no or unknown
 * @param stub         true when nothing was read
 * @param createdAt    when the result was saved
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ExtractionSummary(String id, String jobId, String documentId, String docType, String route,
                                String parser, String groundedness,
                                @JsonSetter(nulls = Nulls.AS_EMPTY) boolean stub,
                                @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime createdAt) {
}
