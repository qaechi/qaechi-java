package io.github.qaechi.outbox.spring;

/**
 * Told about what the outbox does, for metrics or logs. Every bean of this type is called;
 * exceptions are not caught.
 */
public interface QaechiOutboxListener {

    /**
     * A request was written. It is sent only if the transaction commits.
     *
     * @param jobId the job
     * @param topic the topic it is routed to
     */
    default void requested(String jobId, String topic) {
    }

    /**
     * Old rows were deleted.
     *
     * @param rows how many
     */
    default void purged(long rows) {
    }
}
