package io.github.qaechi.outbox.autoconfigure;

import io.github.qaechi.outbox.Outbox;
import io.github.qaechi.outbox.spring.QaechiOutbox;
import io.github.qaechi.outbox.spring.QaechiOutboxListener;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Tracer;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * A {@link QaechiOutbox} on the application's {@link DataSource}, the purge of old rows, and,
 * when present, Micrometer metrics and the traceparent of Micrometer Tracing's current span.
 */
@AutoConfiguration(after = {DataSourceAutoConfiguration.class, DataSourceTransactionManagerAutoConfiguration.class},
        afterName = {"org.springframework.boot.micrometer.tracing.autoconfigure.MicrometerTracingAutoConfiguration",
                "org.springframework.boot.micrometer.metrics.autoconfigure.CompositeMeterRegistryAutoConfiguration"})
@ConditionalOnClass({Outbox.class, DataSource.class})
@ConditionalOnBean(DataSource.class)
@EnableConfigurationProperties(QaechiOutboxProperties.class)
public class QaechiOutboxAutoConfiguration {

    /** Created by Spring. */
    public QaechiOutboxAutoConfiguration() {
    }

    /**
     * The table and options.
     *
     * @param properties  {@code qaechi.outbox.*}
     * @param traceparent the current span's traceparent, when tracing is on
     * @return the outbox
     */
    @Bean
    @ConditionalOnMissingBean
    public Outbox qaechiOutboxTable(QaechiOutboxProperties properties,
                                    ObjectProvider<TraceparentSource> traceparent) {
        Outbox.Builder b = Outbox.builder()
                .table(properties.table())
                .topic(properties.topic())
                .jobIdPrefix(properties.jobIdPrefix())
                .dialect(properties.dialect())
                .deleteAfterInsert(properties.deleteAfterInsert());
        TraceparentSource source = traceparent.getIfAvailable();
        if (source != null) {
            b.traceparent(source.supplier());
        }
        return b.build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "qaechi.outbox", name = "initialize-schema", havingValue = "always")
    OutboxSchemaInitializer qaechiOutboxSchemaInitializer(DataSource dataSource, Outbox outbox,
                                                          QaechiOutboxProperties properties) {
        return new OutboxSchemaInitializer(dataSource, outbox, properties.dialect());
    }

    /**
     * The outbox.
     *
     * @param dataSource  the application's data source
     * @param outbox      the table and options
     * @param listeners   told about requests and purges
     * @param initializer creates the table first, when asked to
     * @return the outbox
     */
    @Bean
    @ConditionalOnMissingBean
    public QaechiOutbox qaechiOutbox(DataSource dataSource, Outbox outbox,
                                     ObjectProvider<QaechiOutboxListener> listeners,
                                     ObjectProvider<OutboxSchemaInitializer> initializer) {
        initializer.ifAvailable(i -> { });
        return new QaechiOutbox(dataSource, outbox, listeners.orderedStream().toList());
    }

    @Bean
    @ConditionalOnProperty(prefix = "qaechi.outbox.purge", name = "enabled", matchIfMissing = true)
    OutboxPurger qaechiOutboxPurger(DataSource dataSource, Outbox outbox, QaechiOutboxProperties properties,
                                    ObjectProvider<QaechiOutboxListener> listeners) {
        return new OutboxPurger(dataSource, outbox, properties.purge(), listeners.orderedStream().toList());
    }

    /** Where the traceparent comes from; a type of its own so it never clashes with other beans. */
    @FunctionalInterface
    interface TraceparentSource {
        Supplier<String> supplier();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(Tracer.class)
    static class TracingConfiguration {

        @Bean
        @ConditionalOnBean(Tracer.class)
        TraceparentSource qaechiOutboxTraceparent(Tracer tracer) {
            return () -> Traceparents.of(tracer);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(MeterRegistry.class)
    static class MetricsConfiguration {

        /** {@code qaechi.outbox.requests} (by topic) and {@code qaechi.outbox.purged}. */
        @Bean
        @ConditionalOnBean(MeterRegistry.class)
        QaechiOutboxListener qaechiOutboxMetrics(MeterRegistry registry) {
            Counter purged = Counter.builder("qaechi.outbox.purged")
                    .description("Outbox rows deleted after the retention").baseUnit("rows").register(registry);
            return new QaechiOutboxListener() {
                @Override
                public void requested(String jobId, String topic) {
                    Counter.builder("qaechi.outbox.requests").description("Parse jobs written to the outbox")
                            .tag("topic", topic).register(registry).increment();
                }

                @Override
                public void purged(long rows) {
                    purged.increment(rows);
                }
            };
        }
    }
}
