package io.github.qaechi.client;

import io.github.qaechi.contracts.ErrorCodes;

/** A job finished with status failed. */
public class QaechiJobFailedException extends QaechiException {

    private static final long serialVersionUID = 1L;

    private final transient Job job;

    /**
     * A failed job.
     *
     * @param job the job as the parser reported it
     */
    public QaechiJobFailedException(Job job) {
        super("job " + job.jobId() + " failed" + (job.errorCode() == null ? "" : " (" + job.errorCode() + ")")
                + (job.error() == null ? "" : ": " + job.error()));
        this.job = job;
    }

    /**
     * The failed job.
     *
     * @return the job
     */
    public Job job() {
        return job;
    }

    /**
     * The error code to act on: unknown codes count as {@link ErrorCodes#INTERNAL}.
     *
     * @return the normalized code; {@link ErrorCodes#INTERNAL} when the parser gave none
     */
    public String errorCode() {
        String code = ErrorCodes.normalize(job.errorCode());
        return code == null ? ErrorCodes.INTERNAL : code;
    }

    /**
     * Whether submitting the same request again may succeed.
     *
     * @return see {@link ErrorCodes#retryable(String)}
     */
    public boolean retryable() {
        return ErrorCodes.retryable(errorCode());
    }
}
