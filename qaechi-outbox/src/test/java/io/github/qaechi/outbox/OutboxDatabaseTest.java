package io.github.qaechi.outbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.qaechi.contracts.FieldSpec;
import io.github.qaechi.contracts.JobMessage;
import io.github.qaechi.contracts.JobRequest;
import io.github.qaechi.contracts.Topics;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.testcontainers.containers.JdbcDatabaseContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/** The outbox against real PostgreSQL and MySQL. Skipped where Docker is not available. */
@Testcontainers(disabledWithoutDocker = true)
class OutboxDatabaseTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:19.0-alpine");

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

    static final JobRequest REQUEST = JobRequest.builder("contract-7", "2026/12/contract-7.pdf", "contract")
            .field("party", FieldSpec.TEXT).build();
    static final String TRACEPARENT = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

    static Stream<Dialect> dialects() {
        return Stream.of(Dialect.POSTGRESQL, Dialect.MYSQL);
    }

    static Connection connect(Dialect d) throws SQLException {
        JdbcDatabaseContainer<?> c = d == Dialect.POSTGRESQL ? POSTGRES : MYSQL;
        return DriverManager.getConnection(c.getJdbcUrl(), c.getUsername(), c.getPassword());
    }

    static void execute(Connection c, String script) throws SQLException {
        try (Statement s = c.createStatement()) {
            for (String sql : script.replaceAll("(?m)^--.*$", "").split(";")) {
                if (!sql.isBlank()) {
                    s.execute(sql);
                }
            }
        }
    }

    static long count(Connection c, String table) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT count(*) FROM " + table)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    @AfterEach
    void drop() throws SQLException {
        for (Dialect d : dialects().toList()) {
            try (Connection c = connect(d); Statement s = c.createStatement()) {
                s.execute("DROP TABLE IF EXISTS qaechi_outbox");
            }
        }
    }

    @ParameterizedTest
    @MethodSource("dialects")
    void committedWithTheCallersData(Dialect d) throws Exception {
        Outbox outbox = Outbox.builder().traceparent(() -> TRACEPARENT).build();
        try (Connection c = connect(d)) {
            execute(c, outbox.ddl(d));
            execute(c, outbox.ddl(d)); // IF NOT EXISTS: running it again is harmless
            c.setAutoCommit(false);
            String jobId = outbox.request(c, REQUEST);
            c.commit();

            try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(
                    "SELECT id, aggregatetype, aggregateid, type, payload, traceparent, created_at FROM qaechi_outbox")) {
                rs.next();
                assertEquals(Topics.JOBS, rs.getString("aggregatetype"));
                assertEquals("contract-7", rs.getString("aggregateid"));
                assertEquals("JobMessage", rs.getString("type"));
                assertEquals(TRACEPARENT, rs.getString("traceparent"));
                JobMessage stored = JsonMapper.builder().build().readValue(rs.getString("payload"), JobMessage.class);
                assertEquals(JobMessage.of(jobId, REQUEST), stored);
            }
        }
    }

    @ParameterizedTest
    @MethodSource("dialects")
    void rolledBackWithTheCallersData(Dialect d) throws Exception {
        Outbox outbox = Outbox.builder().build();
        try (Connection c = connect(d)) {
            execute(c, outbox.ddl(d));
            c.setAutoCommit(false);
            outbox.request(c, REQUEST);
            c.rollback();
            assertEquals(0, count(c, "qaechi_outbox"));
            c.setAutoCommit(true);
            assertThrows(IllegalStateException.class, () -> outbox.request(c, REQUEST));
        }
    }

    @ParameterizedTest
    @MethodSource("dialects")
    void deleteAfterInsertLeavesTheTableEmpty(Dialect d) throws Exception {
        Outbox outbox = Outbox.builder().deleteAfterInsert(true).build();
        try (Connection c = connect(d)) {
            execute(c, outbox.ddl(d));
            c.setAutoCommit(false);
            outbox.request(c, REQUEST);
            c.commit();
            assertEquals(0, count(c, "qaechi_outbox"));
        }
    }

    @ParameterizedTest
    @MethodSource("dialects")
    void purgeDeletesOnlyOldRows(Dialect d) throws Exception {
        Outbox outbox = Outbox.builder().build();
        try (Connection c = connect(d)) {
            execute(c, outbox.ddl(d));
            c.setAutoCommit(false);
            for (int i = 0; i < 5; i++) {
                outbox.request(c, REQUEST);
            }
            c.commit();
            c.setAutoCommit(true);
            String ago = d == Dialect.POSTGRESQL ? "now() - interval '8 days'" : "NOW(6) - INTERVAL 8 DAY";
            try (Statement s = c.createStatement()) {
                s.executeUpdate("UPDATE qaechi_outbox SET created_at = " + ago + " WHERE aggregateid = 'contract-7'");
            }
            outbox.request(connectInTx(c), REQUEST);
            c.commit();
            c.setAutoCommit(true);

            assertEquals(5, outbox.purge(c, Duration.ofDays(7), 2), "three batches: 2, 2, 1");
            assertEquals(1, count(c, "qaechi_outbox"));
            assertEquals(0, outbox.purge(c, Duration.ofDays(7), 2));
        }
    }

    private static Connection connectInTx(Connection c) throws SQLException {
        c.setAutoCommit(false);
        return c;
    }

    @ParameterizedTest
    @MethodSource("dialects")
    void detectsTheDialect(Dialect d) throws Exception {
        try (Connection c = connect(d)) {
            assertEquals(d, Dialect.of(c));
        }
    }
}
