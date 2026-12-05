package io.github.qaechi.client;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import io.github.qaechi.contracts.ErrorCodes;
import java.time.OffsetDateTime;

/**
 * A job as {@code POST /jobs} and {@code GET /jobs/{id}} return it.
 *
 * @param jobId      the job's ID, chosen by the parser
 * @param status     {@link #QUEUED}, {@link #RUNNING}, {@link #SUCCEEDED} or {@link #FAILED}
 * @param documentId the caller's document ID
 * @param docType    document type
 * @param createdAt  when it was accepted
 * @param finishedAt when it finished, or null
 * @param error      what went wrong, for people
 * @param errorCode  what went wrong, for programs: see {@link ErrorCodes}
 * @param resultId   the result, when succeeded
 * @param attempts   deliveries to a worker in queue mode; 0 for jobs run in the API process
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Job(String jobId, String status, String documentId, String docType,
                  @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime createdAt,
                  @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime finishedAt,
                  String error, String errorCode, String resultId,
                  @JsonSetter(nulls = Nulls.AS_EMPTY) int attempts) {

    /** Waiting for a worker. */
    public static final String QUEUED = "queued";
    /** Being parsed. */
    public static final String RUNNING = "running";
    /** Finished with a result. */
    public static final String SUCCEEDED = "succeeded";
    /** Finished without a result. */
    public static final String FAILED = "failed";

    /**
     * Whether the job will not change any more.
     *
     * @return status is succeeded or failed
     */
    @JsonIgnore
    public boolean finished() {
        return SUCCEEDED.equals(status) || FAILED.equals(status);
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
}
