package io.github.qaechi.outbox;

import io.github.qaechi.contracts.JobMessage;
import io.github.qaechi.contracts.JobRequest;
import io.github.qaechi.contracts.Topics;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes parse requests to the outbox table, in the caller's transaction. Immutable and
 * thread-safe; build one and share it.
 *
 * <p>Every write needs a connection with auto-commit off: the point of an outbox is that the
 * request is committed, or rolled back, with the caller's own data.
 */
public final class Outbox {

    /** The default table name. */
    public static final String DEFAULT_TABLE = "qaechi_outbox";
    /** The default prefix of generated job IDs. */
    public static final String DEFAULT_JOB_ID_PREFIX = "qo-";
    /** The value of the {@code type} column. */
    public static final String TYPE = "JobMessage";

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,62}");
    private static final Pattern TABLE = Pattern.compile("(?:" + IDENTIFIER + "\\.)?" + IDENTIFIER);
    private static final Pattern PREFIX = Pattern.compile("[A-Za-z0-9._:-]{0,100}");
    private static final Pattern TRACEPARENT = Pattern.compile("[0-9a-f]{2}-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}");
    private static final Pattern DDL_NAMES = Pattern.compile("\\bqaechi_outbox(_created_at)?\\b");

    private final String table;
    private final String topic;
    private final String jobIdPrefix;
    private final Dialect dialect;
    private final boolean deleteAfterInsert;
    private final Supplier<String> traceparent;
    private final JsonMapper json = JsonMapper.builder().build();

    private Outbox(Builder b) {
        this.table = b.table;
        this.topic = b.topic;
        this.jobIdPrefix = b.jobIdPrefix;
        this.dialect = b.dialect;
        this.deleteAfterInsert = b.deleteAfterInsert;
        this.traceparent = b.traceparent;
    }

    /**
     * Start building an outbox.
     *
     * @return a builder with the defaults: table {@value #DEFAULT_TABLE}, topic {@link Topics#JOBS}
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * The outbox table.
     *
     * @return the table name, possibly with a schema
     */
    public String table() {
        return table;
    }

    /**
     * The topic requests are routed to.
     *
     * @return the {@code aggregatetype} written with every row
     */
    public String topic() {
        return topic;
    }

    /**
     * A new job ID: the prefix and a random UUID.
     *
     * @return the ID, for example {@code qo-0b6c...}
     */
    public String newJobId() {
        return jobIdPrefix + UUID.randomUUID();
    }

    /**
     * Whether a job ID was made by an outbox with this prefix.
     *
     * @param jobId a job ID, for example from a result event
     * @return the ID starts with this outbox's prefix
     */
    public boolean owns(String jobId) {
        return jobId != null && jobId.startsWith(jobIdPrefix);
    }

    /**
     * Request a parse job in the connection's transaction.
     *
     * @param connection a connection with auto-commit off
     * @param request    what to parse
     * @return the new job's ID; keep it with your own row to find the result
     * @throws SQLException          when the insert fails
     * @throws IllegalStateException when the connection is in auto-commit mode
     */
    public String request(Connection connection, JobRequest request) throws SQLException {
        String jobId = newJobId();
        request(connection, JobMessage.of(jobId, request));
        return jobId;
    }

    /**
     * Request a parse job that belongs to a batch run.
     *
     * @param connection a connection with auto-commit off
     * @param request    what to parse
     * @param runId      the run, returned as is in the result event
     * @return the new job's ID
     * @throws SQLException          when the insert fails
     * @throws IllegalStateException when the connection is in auto-commit mode
     */
    public String request(Connection connection, JobRequest request, String runId) throws SQLException {
        String jobId = newJobId();
        request(connection, JobMessage.of(jobId, request, runId));
        return jobId;
    }

    /**
     * Write a job message you made yourself, with your own job ID.
     *
     * @param connection a connection with auto-commit off
     * @param message    the message
     * @throws SQLException          when the insert fails
     * @throws IllegalStateException when the connection is in auto-commit mode
     */
    public void request(Connection connection, JobMessage message) throws SQLException {
        Objects.requireNonNull(message, "message");
        if (connection.getAutoCommit()) {
            throw new IllegalStateException("the outbox needs a transaction: turn auto-commit off and commit the "
                    + "request with your own data");
        }
        Dialect d = dialect != null ? dialect : Dialect.of(connection);
        UUID id = UUID.randomUUID();
        try (PreparedStatement ps = connection.prepareStatement(d.insert(table))) {
            ps.setObject(1, d.id(id));
            ps.setString(2, topic);
            ps.setString(3, message.request().documentId());
            ps.setString(4, TYPE);
            ps.setString(5, json.writeValueAsString(message));
            ps.setString(6, traceparent());
            ps.executeUpdate();
        }
        if (deleteAfterInsert) {
            // The INSERT stays in the write-ahead log (or binlog), which is all the relay reads.
            try (PreparedStatement ps = connection.prepareStatement("DELETE FROM " + table + " WHERE id = ?")) {
                ps.setObject(1, d.id(id));
                ps.executeUpdate();
            }
        }
    }

    /**
     * Delete rows older than the retention, in batches. With auto-commit on, each batch commits
     * on its own, so a large backlog never holds locks for long.
     *
     * @param connection a connection
     * @param olderThan  how old a row must be; the database clock decides
     * @param batchSize  rows per DELETE
     * @return the rows deleted
     * @throws SQLException when a delete fails
     */
    public long purge(Connection connection, Duration olderThan, int batchSize) throws SQLException {
        if (olderThan == null || olderThan.isNegative() || batchSize < 1) {
            throw new IllegalArgumentException("olderThan must not be negative and batchSize must be positive");
        }
        Dialect d = dialect != null ? dialect : Dialect.of(connection);
        long total = 0;
        try (PreparedStatement ps = connection.prepareStatement(d.purge(table))) {
            while (true) {
                ps.setLong(1, olderThan.toSeconds());
                ps.setInt(2, batchSize);
                int n = ps.executeUpdate();
                total += n;
                if (n < batchSize) {
                    return total;
                }
            }
        }
    }

    /**
     * The CREATE TABLE statements for this outbox's table, for your migration tool.
     *
     * @param dialect the database
     * @return the SQL, statements separated by {@code ;}
     */
    public String ddl(Dialect dialect) {
        return ddl(dialect, table);
    }

    /**
     * The CREATE TABLE statements for an outbox table.
     *
     * @param dialect the database
     * @param table   the table name, optionally with a schema
     * @return the SQL, statements separated by {@code ;}
     */
    public static String ddl(Dialect dialect, String table) {
        String name = checkTable(table);
        String base = name.substring(name.indexOf('.') + 1);
        String sql;
        try (InputStream in = Outbox.class.getResourceAsStream(dialect.ddlResource())) {
            sql = new String(Objects.requireNonNull(in, dialect.ddlResource()).readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Matcher m = DDL_NAMES.matcher(sql);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(m.group(1) == null ? name : base + "_created_at"));
        }
        m.appendTail(out);
        return out.toString();
    }

    private String traceparent() {
        String value = traceparent == null ? null : traceparent.get();
        return value != null && TRACEPARENT.matcher(value).matches() ? value : null;
    }

    private static String checkTable(String table) {
        if (table == null || !TABLE.matcher(table).matches()) {
            throw new IllegalArgumentException("table must be a plain name, optionally schema.name: " + table);
        }
        return table;
    }

    /** Builds an {@link Outbox}. */
    public static final class Builder {
        private String table = DEFAULT_TABLE;
        private String topic = Topics.JOBS;
        private String jobIdPrefix = DEFAULT_JOB_ID_PREFIX;
        private Dialect dialect;
        private boolean deleteAfterInsert;
        private Supplier<String> traceparent;

        private Builder() {
        }

        /**
         * The outbox table. Default {@value Outbox#DEFAULT_TABLE}.
         *
         * @param table a plain name, optionally {@code schema.name}
         * @return this builder
         */
        public Builder table(String table) {
            this.table = checkTable(table);
            return this;
        }

        /**
         * The topic requests are routed to. Default {@link Topics#JOBS}; another topic for jobs a
         * separate group of workers runs, for example {@link Topics#BATCH_JOBS}.
         *
         * @param topic the topic, at most 64 characters
         * @return this builder
         */
        public Builder topic(String topic) {
            if (topic == null || topic.isEmpty() || topic.length() > 64) {
                throw new IllegalArgumentException("topic must be 1 to 64 characters");
            }
            this.topic = topic;
            return this;
        }

        /**
         * The prefix of generated job IDs. Default {@value Outbox#DEFAULT_JOB_ID_PREFIX}. Give each
         * service its own, for example {@code qo-contracts-}, to tell its results from others'.
         *
         * @param jobIdPrefix letters, digits and {@code . _ : -}, at most 100 characters
         * @return this builder
         */
        public Builder jobIdPrefix(String jobIdPrefix) {
            if (jobIdPrefix == null || !PREFIX.matcher(jobIdPrefix).matches()) {
                throw new IllegalArgumentException("jobIdPrefix may hold letters, digits and . _ : - only");
            }
            this.jobIdPrefix = jobIdPrefix;
            return this;
        }

        /**
         * The database. Default: read from each connection's metadata.
         *
         * @param dialect the dialect
         * @return this builder
         */
        public Builder dialect(Dialect dialect) {
            this.dialect = dialect;
            return this;
        }

        /**
         * Delete each row in the same transaction right after inserting it. The table then stays
         * empty; the relay still sees the INSERT in the write-ahead log. Default false.
         *
         * @param deleteAfterInsert whether to delete right away
         * @return this builder
         */
        public Builder deleteAfterInsert(boolean deleteAfterInsert) {
            this.deleteAfterInsert = deleteAfterInsert;
            return this;
        }

        /**
         * Where the W3C {@code traceparent} of the current span comes from, so the parse job joins
         * the caller's trace. Values that are not a valid traceparent are left out.
         *
         * @param traceparent returns the current traceparent, or null
         * @return this builder
         */
        public Builder traceparent(Supplier<String> traceparent) {
            this.traceparent = traceparent;
            return this;
        }

        /**
         * Build the outbox.
         *
         * @return the outbox
         */
        public Outbox build() {
            return new Outbox(this);
        }
    }
}
