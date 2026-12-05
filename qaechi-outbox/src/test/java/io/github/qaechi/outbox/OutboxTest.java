package io.github.qaechi.outbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.qaechi.contracts.FieldSpec;
import io.github.qaechi.contracts.JobMessage;
import io.github.qaechi.contracts.JobRequest;
import io.github.qaechi.contracts.Topics;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What the outbox sends to the database, without a database. */
class OutboxTest {

    static final JobRequest REQUEST = JobRequest.builder("contract-7", "2026/12/contract-7.pdf", "contract")
            .field("party", FieldSpec.TEXT).field("amount", FieldSpec.NUMBER).build();
    static final String TRACEPARENT = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

    final FakeJdbc db = new FakeJdbc();

    @Test
    void requestInsertsTheJobMessage() throws Exception {
        Outbox outbox = Outbox.builder().traceparent(() -> TRACEPARENT).build();
        String jobId = outbox.request(db.connection(), REQUEST);

        assertTrue(jobId.matches("qo-[0-9a-f-]{36}"), jobId);
        assertTrue(outbox.owns(jobId));
        var insert = db.executed.get(0);
        assertEquals("INSERT INTO qaechi_outbox (id, aggregatetype, aggregateid, type, payload, traceparent) "
                + "VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?)", insert.sql());
        assertInstanceOf(UUID.class, insert.params().get(1), "PostgreSQL gets a uuid");
        assertEquals(Topics.JOBS, insert.params().get(2));
        assertEquals("contract-7", insert.params().get(3), "Kafka key: documentId");
        assertEquals("JobMessage", insert.params().get(4));
        assertEquals(TRACEPARENT, insert.params().get(6));
        JsonNode payload = JsonMapper.builder().build().readTree((String) insert.params().get(5));
        assertEquals("1", payload.get("specVersion").stringValue());
        assertEquals(jobId, payload.get("jobId").stringValue());
        assertEquals("number", payload.get("request").get("fields").get(1).get("kind").stringValue());
        assertFalse(payload.has("runId"));
        assertEquals(1, db.executed.size());
    }

    @Test
    void mysqlAndOptions() throws Exception {
        db.product = "MySQL";
        Outbox outbox = Outbox.builder().table("app.outbox").topic(Topics.BATCH_JOBS).jobIdPrefix("qo-contracts-")
                .deleteAfterInsert(true).traceparent(() -> "not-a-traceparent").build();
        String jobId = outbox.request(db.connection(), REQUEST, "nightly");

        assertTrue(jobId.startsWith("qo-contracts-"));
        assertFalse(Outbox.builder().build().owns("other-1"));
        var insert = db.executed.get(0);
        assertTrue(insert.sql().startsWith("INSERT INTO app.outbox "), insert.sql());
        assertTrue(insert.sql().endsWith("CAST(? AS JSON), ?)"), insert.sql());
        assertInstanceOf(String.class, insert.params().get(1), "MySQL gets char(36)");
        assertEquals(Topics.BATCH_JOBS, insert.params().get(2));
        assertNull(insert.params().get(6), "an invalid traceparent is left out");
        assertTrue(((String) insert.params().get(5)).contains("\"runId\":\"nightly\""));
        var delete = db.executed.get(1);
        assertEquals("DELETE FROM app.outbox WHERE id = ?", delete.sql());
        assertEquals(insert.params().get(1), delete.params().get(1));
    }

    @Test
    void ownJobMessage() throws Exception {
        Outbox.builder().dialect(Dialect.POSTGRESQL).build()
                .request(db.connection(), JobMessage.of("my-own-id", REQUEST));
        assertTrue(((String) db.executed.get(0).params().get(5)).contains("\"jobId\":\"my-own-id\""));
    }

    @Test
    void refusesAutoCommit() {
        db.autoCommit = true;
        var e = assertThrows(IllegalStateException.class,
                () -> Outbox.builder().build().request(db.connection(), REQUEST));
        assertTrue(e.getMessage().contains("transaction"));
        assertTrue(db.executed.isEmpty());
    }

    @Test
    void unsupportedDatabase() {
        db.product = "Oracle";
        assertThrows(IllegalArgumentException.class, () -> Outbox.builder().build().request(db.connection(), REQUEST));
    }

    @Test
    void purgeRunsInBatchesUntilFewerRowsThanTheBatch() throws Exception {
        db.autoCommit = true;
        db.updates.addAll(List.of(100, 100, 37));
        long n = Outbox.builder().build().purge(db.connection(), Duration.ofDays(7), 100);
        assertEquals(237, n);
        assertEquals(3, db.executed.size());
        var first = db.executed.get(0);
        assertTrue(first.sql().contains("make_interval(secs => ?)"), first.sql());
        assertEquals(604800L, first.params().get(1));
        assertEquals(100, first.params().get(2));

        db.executed.clear();
        db.product = "MySQL";
        db.updates.add(0);
        assertEquals(0, Outbox.builder().build().purge(db.connection(), Duration.ZERO, 10));
        assertEquals("DELETE FROM qaechi_outbox WHERE created_at < NOW(6) - INTERVAL ? SECOND LIMIT ?",
                db.executed.get(0).sql());
        assertThrows(IllegalArgumentException.class,
                () -> Outbox.builder().build().purge(db.connection(), Duration.ofDays(1), 0));
    }

    @Test
    void ddl() {
        String pg = Outbox.builder().build().ddl(Dialect.POSTGRESQL);
        assertTrue(pg.contains("CREATE TABLE IF NOT EXISTS qaechi_outbox ("));
        assertTrue(pg.contains("CREATE INDEX IF NOT EXISTS qaechi_outbox_created_at ON qaechi_outbox (created_at)"));

        String custom = Outbox.ddl(Dialect.POSTGRESQL, "app.outbox");
        assertTrue(custom.contains("CREATE TABLE IF NOT EXISTS app.outbox ("));
        assertTrue(custom.contains("CREATE INDEX IF NOT EXISTS outbox_created_at ON app.outbox (created_at)"));
        assertFalse(custom.contains("qaechi_outbox"));

        String mysql = Outbox.ddl(Dialect.MYSQL, "qaechi_outbox2");
        assertTrue(mysql.contains("CREATE TABLE IF NOT EXISTS qaechi_outbox2 ("));
        assertTrue(mysql.contains("KEY qaechi_outbox2_created_at (created_at)"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "a b", "x;drop table y", "a.b.c", "1abc", "\"quoted\""})
    void badTableNames(String table) {
        assertThrows(IllegalArgumentException.class, () -> Outbox.builder().table(table));
    }

    @Test
    void builderLimits() {
        assertThrows(IllegalArgumentException.class, () -> Outbox.builder().topic(""));
        assertThrows(IllegalArgumentException.class, () -> Outbox.builder().topic("t".repeat(65)));
        assertThrows(IllegalArgumentException.class, () -> Outbox.builder().jobIdPrefix("bad prefix"));
        assertThrows(IllegalArgumentException.class, () -> Outbox.builder().jobIdPrefix(null));
        assertEquals("", Outbox.builder().jobIdPrefix("").build().newJobId().substring(0, 0));
    }
}
