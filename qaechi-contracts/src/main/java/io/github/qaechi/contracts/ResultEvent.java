package io.github.qaechi.contracts;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * Kafka topic {@link Topics#RESULTS}, key = documentId. One per finished job. Fetch the values
 * with {@code GET /results/{resultId}}.
 *
 * @param specVersion  always {@link Contract#SPEC_VERSION}
 * @param jobId        the job
 * @param documentId   the caller's document ID
 * @param docType      document type
 * @param status       {@link #SUCCEEDED} or {@link #FAILED}
 * @param resultId     the result, when succeeded
 * @param route        how it was read, see {@link Extraction#route()}
 * @param groundedness see {@link Extraction#groundedness()}
 * @param error        what went wrong, for people
 * @param errorCode    what went wrong, for programs: see {@link ErrorCodes}. Since contract 1.1
 * @param runId        the {@code runId} of the job message, returned as is. Since contract 1.1
 * @param attempts     deliveries of the job to a worker
 * @param finishedAt   when the job finished, kept in UTC
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record ResultEvent(String specVersion, String jobId, String documentId, String docType, String status,
                          String resultId, String route, String groundedness, String error, String errorCode,
                          String runId, @JsonSetter(nulls = Nulls.AS_EMPTY) int attempts,
                          @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime finishedAt) {

    /** The job finished with a result. */
    public static final String SUCCEEDED = "succeeded";
    /** The job finished without a result. */
    public static final String FAILED = "failed";

    /** Checks the version and the required parts. */
    public ResultEvent {
        specVersion = Contract.specVersion(specVersion);
        Checks.notNull("jobId", jobId);
        Checks.notNull("documentId", documentId);
        Checks.notNull("docType", docType);
        if (!SUCCEEDED.equals(status) && !FAILED.equals(status)) {
            throw new IllegalArgumentException("status must be succeeded or failed: " + status);
        }
        Checks.max("errorCode", errorCode, 64);
        Checks.max("runId", runId, 200);
        finishedAt = finishedAt == null ? null : finishedAt.withOffsetSameInstant(ZoneOffset.UTC);
    }

    /**
     * Whether the job has a result.
     *
     * @return status is succeeded
     */
    @JsonIgnore
    public boolean succeeded() {
        return SUCCEEDED.equals(status);
    }

    /**
     * The error code to act on: unknown codes count as {@link ErrorCodes#INTERNAL}.
     *
     * @return the normalized code, or null when the job succeeded
     */
    @JsonIgnore
    public String knownErrorCode() {
        return ErrorCodes.normalize(errorCode);
    }
}
