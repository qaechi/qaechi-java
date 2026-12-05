package io.github.qaechi.outbox;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;

/** The databases the outbox table is defined for. */
public enum Dialect {

    /** PostgreSQL 13 and later: {@code uuid} id, {@code jsonb} payload. */
    POSTGRESQL("postgresql.sql",
            "INSERT INTO %s (id, aggregatetype, aggregateid, type, payload, traceparent) "
                    + "VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?)",
            "DELETE FROM %1$s WHERE id IN (SELECT id FROM %1$s WHERE created_at < now() - make_interval(secs => ?) "
                    + "LIMIT ?)"),

    /** MySQL 8.4 and later: {@code char(36)} id, {@code json} payload. */
    MYSQL("mysql.sql",
            "INSERT INTO %s (id, aggregatetype, aggregateid, type, payload, traceparent) "
                    + "VALUES (?, ?, ?, ?, CAST(? AS JSON), ?)",
            "DELETE FROM %s WHERE created_at < NOW(6) - INTERVAL ? SECOND LIMIT ?");

    private final String ddlResource;
    private final String insert;
    private final String purge;

    Dialect(String ddlResource, String insert, String purge) {
        this.ddlResource = ddlResource;
        this.insert = insert;
        this.purge = purge;
    }

    /**
     * The dialect of a connection's database.
     *
     * @param connection an open connection
     * @return the dialect
     * @throws SQLException             when the metadata cannot be read
     * @throws IllegalArgumentException for a database without an outbox definition
     */
    public static Dialect of(Connection connection) throws SQLException {
        String product = connection.getMetaData().getDatabaseProductName();
        String p = product == null ? "" : product.toLowerCase(Locale.ROOT);
        if (p.contains("postgres")) {
            return POSTGRESQL;
        }
        if (p.contains("mysql")) {
            return MYSQL;
        }
        throw new IllegalArgumentException("no outbox table for " + product + "; supported: PostgreSQL, MySQL");
    }

    String ddlResource() {
        return "/db/qaechi-outbox/" + ddlResource;
    }

    String insert(String table) {
        return String.format(Locale.ROOT, insert, table);
    }

    String purge(String table) {
        return String.format(Locale.ROOT, purge, table);
    }

    Object id(java.util.UUID id) {
        return this == POSTGRESQL ? id : id.toString();
    }
}
