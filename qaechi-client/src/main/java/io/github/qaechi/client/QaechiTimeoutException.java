package io.github.qaechi.client;

/** A job did not finish in time. It may still finish: look it up later with {@link QaechiClient#job(String)}. */
public class QaechiTimeoutException extends QaechiException {

    private static final long serialVersionUID = 1L;

    private final transient Job job;

    /**
     * A job still running at the deadline.
     *
     * @param job the job as last seen
     */
    public QaechiTimeoutException(Job job) {
        super("job " + job.jobId() + " still " + job.status() + " at the deadline");
        this.job = job;
    }

    /**
     * The job as last seen.
     *
     * @return the job
     */
    public Job job() {
        return job;
    }
}
