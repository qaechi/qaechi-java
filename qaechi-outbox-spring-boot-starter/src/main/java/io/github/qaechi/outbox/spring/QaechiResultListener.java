package io.github.qaechi.outbox.spring;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.core.annotation.AliasFor;
import org.springframework.kafka.annotation.KafkaListener;

/**
 * Receives result events: a {@link KafkaListener} on {@code qaechi.parse.results} whose method
 * takes an {@link io.github.qaechi.contracts.ResultEvent}.
 *
 * <pre>{@code
 * @QaechiResultListener(groupId = "contracts")
 * void onResult(ResultEvent event) {
 *     contracts.markParsed(event.jobId(), event.resultId(), event.status());
 * }
 * }</pre>
 *
 * <p>The group ID is required: every service needs its own group to see every event. By default
 * ({@code qaechi.outbox.results.own-only=true}) only events for job IDs with this application's
 * prefix ({@code qaechi.outbox.job-id-prefix}) reach the method; give each service its own prefix.
 * Events arrive at least once: make the method idempotent, for example by updating by job ID.
 * A new group starts at the earliest offset (unless {@code spring.kafka.consumer.auto-offset-reset}
 * is set), so results published before the listener first joined are not skipped.
 * Values that are not result events are logged and skipped.
 */
@Target({ElementType.METHOD, ElementType.ANNOTATION_TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@KafkaListener(containerFactory = QaechiResultListener.CONTAINER_FACTORY)
public @interface QaechiResultListener {

    /** The bean name of the listener container factory these listeners use. */
    String CONTAINER_FACTORY = "qaechiResultListenerContainerFactory";

    /**
     * The consumer group of this listener. Required.
     *
     * @return the group ID
     */
    @AliasFor(annotation = KafkaListener.class, attribute = "groupId")
    String groupId();

    /**
     * The topics. Default {@code qaechi.outbox.results.topic}, which defaults to
     * {@code qaechi.parse.results}.
     *
     * @return the topics
     */
    @AliasFor(annotation = KafkaListener.class, attribute = "topics")
    String[] topics() default "${qaechi.outbox.results.topic:qaechi.parse.results}";

    /**
     * The listener container's ID, to start and stop it through the registry.
     *
     * @return the ID, or empty for a generated one
     */
    @AliasFor(annotation = KafkaListener.class, attribute = "id")
    String id() default "";

    /**
     * Consumer threads, up to the topic's partitions.
     *
     * @return the concurrency, or empty for the factory's
     */
    @AliasFor(annotation = KafkaListener.class, attribute = "concurrency")
    String concurrency() default "";

    /**
     * Whether the listener starts with the application.
     *
     * @return {@code true}, {@code false}, a placeholder, or empty for the factory's
     */
    @AliasFor(annotation = KafkaListener.class, attribute = "autoStartup")
    String autoStartup() default "";
}
