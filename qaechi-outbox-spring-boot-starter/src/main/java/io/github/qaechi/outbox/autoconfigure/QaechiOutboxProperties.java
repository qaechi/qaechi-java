package io.github.qaechi.outbox.autoconfigure;

import io.github.qaechi.outbox.Dialect;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the outbox, {@code qaechi.outbox.*}.
 *
 * @param table             the outbox table, optionally {@code schema.name}
 * @param topic             the topic requests are routed to (the {@code aggregatetype} column)
 * @param jobIdPrefix       prefix of generated job IDs; give each service its own
 * @param dialect           the database; read from the connection when not set
 * @param deleteAfterInsert delete each row in the same transaction right after inserting it
 * @param initializeSchema  create the table at startup ({@code always}), or leave it to your
 *                          migration tool ({@code never})
 * @param purge             deleting old rows
 * @param results           receiving result events with {@code @QaechiResultListener}
 */
@ConfigurationProperties("qaechi.outbox")
public record QaechiOutboxProperties(
        @DefaultValue("qaechi_outbox") String table,
        @DefaultValue("qaechi.parse.jobs") String topic,
        @DefaultValue("qo-") String jobIdPrefix,
        Dialect dialect,
        boolean deleteAfterInsert,
        @DefaultValue("never") InitializeSchema initializeSchema,
        @DefaultValue Purge purge,
        @DefaultValue Results results) {

    /** When the starter creates the outbox table. */
    public enum InitializeSchema {
        /** At every startup, with {@code CREATE TABLE IF NOT EXISTS}. */
        ALWAYS,
        /** Never: create it with Flyway or Liquibase from {@code db/qaechi-outbox/*.sql}. */
        NEVER
    }

    /**
     * Deleting old rows. Once the relay has sent a row it is not needed; it is kept for a while to
     * help when something has to be checked.
     *
     * @param enabled   whether to delete old rows
     * @param retention how long rows are kept
     * @param interval  time between purges
     * @param batchSize rows per DELETE
     */
    public record Purge(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("7d") Duration retention,
            @DefaultValue("1h") Duration interval,
            @DefaultValue("1000") int batchSize) {
    }

    /**
     * Receiving result events.
     *
     * @param topic   the result topic
     * @param ownOnly pass only events for job IDs with this application's prefix
     */
    public record Results(
            @DefaultValue("qaechi.parse.results") String topic,
            @DefaultValue("true") boolean ownOnly) {
    }
}
