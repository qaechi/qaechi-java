package io.github.qaechi.outbox.autoconfigure;

import io.github.qaechi.outbox.Outbox;
import io.github.qaechi.outbox.spring.QaechiOutboxListener;
import java.sql.Connection;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.context.SmartLifecycle;

/**
 * Deletes rows older than the retention at a fixed interval, on its own thread, so the
 * application needs no {@code @EnableScheduling}. Every instance purges; the DELETEs are harmless
 * to run side by side.
 */
class OutboxPurger implements SmartLifecycle {

    private static final Log log = LogFactory.getLog(OutboxPurger.class);

    private final DataSource dataSource;
    private final Outbox outbox;
    private final QaechiOutboxProperties.Purge settings;
    private final List<QaechiOutboxListener> listeners;
    private ScheduledExecutorService executor;

    OutboxPurger(DataSource dataSource, Outbox outbox, QaechiOutboxProperties.Purge settings,
                 List<QaechiOutboxListener> listeners) {
        this.dataSource = dataSource;
        this.outbox = outbox;
        this.settings = settings;
        this.listeners = listeners;
    }

    /**
     * Purge once.
     *
     * @return rows deleted, or -1 when the purge failed
     */
    long purge() {
        try (Connection c = dataSource.getConnection()) {
            boolean autoCommit = c.getAutoCommit();
            long rows = outbox.purge(c, settings.retention(), settings.batchSize());
            if (!autoCommit) {
                c.commit();
            }
            if (rows > 0) {
                log.info("qaechi outbox: deleted " + rows + " rows older than " + settings.retention());
            }
            for (QaechiOutboxListener l : listeners) {
                l.purged(rows);
            }
            return rows;
        } catch (Exception e) {
            log.warn("qaechi outbox: purge of " + outbox.table() + " failed, trying again in " + settings.interval(), e);
            return -1;
        }
    }

    @Override
    public synchronized void start() {
        if (executor != null) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "qaechi-outbox-purge");
            t.setDaemon(true);
            return t;
        });
        Duration every = settings.interval();
        executor.scheduleWithFixedDelay(this::purge, every.toMillis(), every.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public synchronized void stop() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    @Override
    public synchronized boolean isRunning() {
        return executor != null;
    }
}
