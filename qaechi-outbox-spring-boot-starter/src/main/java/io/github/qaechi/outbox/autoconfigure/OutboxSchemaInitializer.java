package io.github.qaechi.outbox.autoconfigure;

import io.github.qaechi.outbox.Dialect;
import io.github.qaechi.outbox.Outbox;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.springframework.beans.factory.InitializingBean;

/** Creates the outbox table at startup ({@code qaechi.outbox.initialize-schema=always}). */
class OutboxSchemaInitializer implements InitializingBean {

    private final DataSource dataSource;
    private final Outbox outbox;
    private final Dialect dialect;

    OutboxSchemaInitializer(DataSource dataSource, Outbox outbox, Dialect dialect) {
        this.dataSource = dataSource;
        this.outbox = outbox;
        this.dialect = dialect;
    }

    @Override
    public void afterPropertiesSet() throws SQLException {
        try (Connection c = dataSource.getConnection()) {
            boolean autoCommit = c.getAutoCommit();
            Dialect d = dialect != null ? dialect : Dialect.of(c);
            try (Statement s = c.createStatement()) {
                for (String sql : outbox.ddl(d).replaceAll("(?m)^--.*$", "").split(";")) {
                    if (!sql.isBlank()) {
                        s.execute(sql.strip());
                    }
                }
            }
            if (!autoCommit) {
                c.commit();
            }
        }
    }
}
