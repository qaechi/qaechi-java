package io.github.qaechi.outbox.spring;

import io.github.qaechi.contracts.JobMessage;
import io.github.qaechi.contracts.JobRequest;
import io.github.qaechi.outbox.Outbox;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import javax.sql.DataSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.support.SQLErrorCodeSQLExceptionTranslator;
import org.springframework.jdbc.support.SQLExceptionTranslator;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Requests parse jobs in the current Spring transaction. Call it from a {@code @Transactional}
 * method, next to the code that saves your own data: both commit, or both roll back.
 *
 * <pre>{@code
 * @Transactional
 * public void upload(Contract c) {
 *     contracts.save(c);
 *     c.setParseJobId(outbox.request(JobRequest.builder(c.documentId(), c.storagePath(), "contract")
 *             .field("party", FieldSpec.TEXT)
 *             .build()));
 * }
 * }</pre>
 *
 * <p>It writes with plain JDBC on the transaction's connection, so JPA, jOOQ, MyBatis and
 * {@code JdbcClient} all work, as long as the transaction manager binds a connection of the same
 * {@link DataSource} (Spring's JDBC and JPA transaction managers do).
 */
public class QaechiOutbox {

    private final DataSource dataSource;
    private final Outbox outbox;
    private final List<QaechiOutboxListener> listeners;
    private final SQLExceptionTranslator translator;

    /**
     * An outbox on a data source.
     *
     * @param dataSource the application's data source
     * @param outbox     the table and options
     * @param listeners  told about each request
     */
    public QaechiOutbox(DataSource dataSource, Outbox outbox, List<QaechiOutboxListener> listeners) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        this.outbox = Objects.requireNonNull(outbox, "outbox");
        this.listeners = List.copyOf(listeners);
        this.translator = new SQLErrorCodeSQLExceptionTranslator(dataSource);
    }

    /**
     * Request a parse job in the current transaction.
     *
     * @param request what to parse
     * @return the new job's ID; keep it with your own row to find the result
     * @throws IllegalTransactionStateException when there is no transaction, or it is read-only
     */
    public String request(JobRequest request) {
        return write(c -> outbox.request(c, request));
    }

    /**
     * Request a parse job that belongs to a batch run, in the current transaction.
     *
     * @param request what to parse
     * @param runId   the run, returned as is in the result event
     * @return the new job's ID
     * @throws IllegalTransactionStateException when there is no transaction, or it is read-only
     */
    public String request(JobRequest request, String runId) {
        return write(c -> outbox.request(c, request, runId));
    }

    /**
     * Write a job message you made yourself, with your own job ID, in the current transaction.
     *
     * @param message the message
     * @throws IllegalTransactionStateException when there is no transaction, or it is read-only
     */
    public void request(JobMessage message) {
        write(c -> {
            outbox.request(c, message);
            return message.jobId();
        });
    }

    /**
     * Whether a job ID was made by this outbox (it has this outbox's prefix).
     *
     * @param jobId a job ID, for example from a result event
     * @return the ID has the configured prefix
     */
    public boolean owns(String jobId) {
        return outbox.owns(jobId);
    }

    /**
     * The table and options this bean writes with.
     *
     * @return the outbox
     */
    public Outbox outbox() {
        return outbox;
    }

    private String write(SqlWrite write) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalTransactionStateException("QaechiOutbox needs a transaction: call it from a "
                    + "@Transactional method, so the request commits with your own data");
        }
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalTransactionStateException("QaechiOutbox cannot write in a read-only transaction");
        }
        Connection c = DataSourceUtils.getConnection(dataSource);
        try {
            String jobId = write.apply(c);
            for (QaechiOutboxListener l : listeners) {
                l.requested(jobId, outbox.topic());
            }
            return jobId;
        } catch (SQLException e) {
            DataAccessException translated = translator.translate("qaechi outbox", null, e);
            throw translated != null ? translated : new UncategorizedSQLException("qaechi outbox", null, e);
        } finally {
            DataSourceUtils.releaseConnection(c, dataSource);
        }
    }

    @FunctionalInterface
    private interface SqlWrite {
        String apply(Connection c) throws SQLException;
    }
}
