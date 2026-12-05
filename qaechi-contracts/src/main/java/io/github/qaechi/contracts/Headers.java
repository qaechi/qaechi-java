package io.github.qaechi.contracts;

/** Kafka header names. */
public final class Headers {

    /** W3C trace context, so one trace follows a job across services. */
    public static final String TRACEPARENT = "traceparent";
    /** Why a message was sent to a dead-letter topic. */
    public static final String ERROR = "qaechi-error";

    private Headers() {
    }
}
