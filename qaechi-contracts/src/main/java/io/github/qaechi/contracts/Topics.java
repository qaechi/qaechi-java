package io.github.qaechi.contracts;

/** Default Kafka topic names. Every qaechi module lets you rename them. */
public final class Topics {

    /** {@link JobMessage}s, key = documentId. */
    public static final String JOBS = "qaechi.parse.jobs";
    /** {@link ResultEvent}s, key = documentId. One per finished job. */
    public static final String RESULTS = "qaechi.parse.results";
    /** Job messages a worker could not read, with the reason in {@link Headers#ERROR}. */
    public static final String JOBS_DLQ = "qaechi.parse.jobs.dlq";
    /** Result events a sink could not write. */
    public static final String SINK_DLQ = "qaechi.sink.dlq";
    /** Optional: batch jobs on their own topic and workers. Since contract 1.1. */
    public static final String BATCH_JOBS = "qaechi.batch.jobs";

    private Topics() {
    }
}
