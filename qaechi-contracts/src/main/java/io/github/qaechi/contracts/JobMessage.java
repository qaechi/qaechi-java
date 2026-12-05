package io.github.qaechi.contracts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A job on Kafka topic {@link Topics#JOBS}, key = {@code request.documentId()}. Any system may
 * publish one; a parser worker runs it and answers with a {@link ResultEvent} carrying the same
 * {@code jobId}. A worker skips a {@code jobId} it has already finished, so choose it before you
 * publish (for example in an outbox) and publishing twice is harmless.
 *
 * @param specVersion always {@link Contract#SPEC_VERSION}
 * @param jobId       unique job ID, 1 to 200 characters
 * @param request     what to parse
 * @param runId       batch run this job belongs to, returned as is in the result; null for a
 *                    single job. Since contract 1.1
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record JobMessage(String specVersion, String jobId, JobRequest request, String runId) {

    /** Checks the version and limits; fills in the spec version. */
    public JobMessage {
        specVersion = Contract.specVersion(specVersion);
        Checks.required("jobId", jobId, 200);
        Checks.notNull("request", request);
        Checks.optional("runId", runId, 1, 200);
    }

    /**
     * A message for a single job.
     *
     * @param jobId   unique job ID
     * @param request what to parse
     * @return the message
     */
    public static JobMessage of(String jobId, JobRequest request) {
        return new JobMessage(Contract.SPEC_VERSION, jobId, request, null);
    }

    /**
     * A message for a job that belongs to a batch run.
     *
     * @param jobId   unique job ID
     * @param request what to parse
     * @param runId   the run
     * @return the message
     */
    public static JobMessage of(String jobId, JobRequest request, String runId) {
        return new JobMessage(Contract.SPEC_VERSION, jobId, request, runId);
    }
}
