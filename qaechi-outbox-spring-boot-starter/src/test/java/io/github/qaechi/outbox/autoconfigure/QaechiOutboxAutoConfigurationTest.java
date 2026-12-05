package io.github.qaechi.outbox.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.qaechi.contracts.FieldSpec;
import io.github.qaechi.contracts.JobMessage;
import io.github.qaechi.contracts.JobRequest;
import io.github.qaechi.contracts.Topics;
import io.github.qaechi.outbox.Outbox;
import io.github.qaechi.outbox.spring.QaechiOutbox;
import io.github.qaechi.outbox.spring.QaechiOutboxListener;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.test.simple.SimpleTraceContext;
import io.micrometer.tracing.test.simple.SimpleTracer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class QaechiOutboxAutoConfigurationTest {

    static final JobRequest REQUEST = JobRequest.builder("contract-7", "c/7.pdf", "contract")
            .field("party", FieldSpec.TEXT).build();

    final FakeDataSource db = new FakeDataSource();

    ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(DataSourceTransactionManagerAutoConfiguration.class,
                        QaechiOutboxAutoConfiguration.class))
                .withBean(DataSource.class, db::dataSource);
    }

    static List<String> inserts(List<String> log) {
        return log.stream().filter(l -> l.startsWith("INSERT")).toList();
    }

    @Test
    void writesInTheTransactionAndCommitsWithIt() {
        runner().withUserConfiguration(Recorder.class).run(ctx -> {
            QaechiOutbox outbox = ctx.getBean(QaechiOutbox.class);
            TransactionTemplate tx = new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class));
            String jobId = tx.execute(s -> outbox.request(REQUEST));

            assertThat(jobId).startsWith("qo-");
            assertThat(outbox.owns(jobId)).isTrue();
            assertThat(db.log).hasSize(2);
            assertThat(db.log.get(0)).startsWith("INSERT INTO qaechi_outbox ").contains(Topics.JOBS, "contract-7",
                    "\"jobId\":\"" + jobId + "\"");
            assertThat(db.log.get(1)).isEqualTo("commit");
            assertThat(ctx.getBean(Recorder.class).requested).containsExactly(jobId + " " + Topics.JOBS);
        });
    }

    @Test
    void rolledBackWithTheTransaction() {
        runner().run(ctx -> {
            QaechiOutbox outbox = ctx.getBean(QaechiOutbox.class);
            TransactionTemplate tx = new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class));
            tx.executeWithoutResult(s -> {
                outbox.request(JobMessage.of("mine-1", REQUEST));
                s.setRollbackOnly();
            });
            assertThat(inserts(db.log)).hasSize(1);
            assertThat(db.log).last().isEqualTo("rollback");
        });
    }

    @Test
    void refusesToWriteWithoutATransaction() {
        runner().run(ctx -> {
            QaechiOutbox outbox = ctx.getBean(QaechiOutbox.class);
            assertThatThrownBy(() -> outbox.request(REQUEST)).isInstanceOf(IllegalTransactionStateException.class)
                    .hasMessageContaining("@Transactional");

            TransactionTemplate readOnly = new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class));
            readOnly.setReadOnly(true);
            assertThatThrownBy(() -> readOnly.executeWithoutResult(s -> outbox.request(REQUEST)))
                    .isInstanceOf(IllegalTransactionStateException.class).hasMessageContaining("read-only");
            assertThat(inserts(db.log)).isEmpty();
        });
    }

    @Test
    void properties() {
        runner().withPropertyValues("qaechi.outbox.table=app.outbox", "qaechi.outbox.topic=qaechi.batch.jobs",
                "qaechi.outbox.job-id-prefix=qo-contracts-", "qaechi.outbox.delete-after-insert=true",
                "qaechi.outbox.purge.retention=3d").run(ctx -> {
                    QaechiOutbox outbox = ctx.getBean(QaechiOutbox.class);
                    String jobId = new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class))
                            .execute(s -> outbox.request(REQUEST, "nightly"));
                    assertThat(jobId).startsWith("qo-contracts-");
                    assertThat(db.log.get(0)).startsWith("INSERT INTO app.outbox ").contains("qaechi.batch.jobs",
                            "\"runId\":\"nightly\"");
                    assertThat(db.log.get(1)).startsWith("DELETE FROM app.outbox WHERE id = ?");
                    assertThat(ctx.getBean(QaechiOutboxProperties.class).purge().retention())
                            .isEqualTo(Duration.ofDays(3));
                });
    }

    @Test
    void defaults() {
        runner().run(ctx -> {
            QaechiOutboxProperties p = ctx.getBean(QaechiOutboxProperties.class);
            assertThat(p.table()).isEqualTo("qaechi_outbox");
            assertThat(p.initializeSchema()).isEqualTo(QaechiOutboxProperties.InitializeSchema.NEVER);
            assertThat(p.purge().enabled()).isTrue();
            assertThat(p.purge().retention()).isEqualTo(Duration.ofDays(7));
            assertThat(p.purge().interval()).isEqualTo(Duration.ofHours(1));
            assertThat(p.results().ownOnly()).isTrue();
            assertThat(ctx).hasSingleBean(OutboxPurger.class).doesNotHaveBean(OutboxSchemaInitializer.class);
            assertThat(db.log).isEmpty();
        });
    }

    @Test
    void noDataSourceNoOutbox() {
        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(QaechiOutboxAutoConfiguration.class))
                .run(ctx -> assertThat(ctx).hasNotFailed().doesNotHaveBean(QaechiOutbox.class));
    }

    @Test
    void ownBeanWins() {
        runner().withUserConfiguration(OwnOutbox.class).run(ctx -> assertThat(ctx.getBean(Outbox.class).table())
                .isEqualTo("own_outbox"));
    }

    @Test
    void createsTheTableWhenAsked() {
        runner().withPropertyValues("qaechi.outbox.initialize-schema=always").run(ctx -> {
            assertThat(ctx).hasSingleBean(QaechiOutbox.class);
            assertThat(db.log).anySatisfy(l -> assertThat(l).startsWith("CREATE TABLE IF NOT EXISTS qaechi_outbox ("))
                    .anySatisfy(l -> assertThat(l).startsWith("CREATE INDEX IF NOT EXISTS qaechi_outbox_created_at"));
        });
    }

    @Test
    void purge() {
        runner().withPropertyValues("qaechi.outbox.purge.batch-size=10").withUserConfiguration(Recorder.class)
                .run(ctx -> {
                    db.deleteRows = 4;
                    assertThat(ctx.getBean(OutboxPurger.class).purge()).isEqualTo(4);
                    assertThat(db.log.get(0)).contains("make_interval").endsWith("[604800, 10]");
                    assertThat(ctx.getBean(Recorder.class).purged).containsExactly(4L);
                });
        runner().withPropertyValues("qaechi.outbox.purge.enabled=false")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(OutboxPurger.class));
    }

    @Test
    void metrics() {
        runner().withBean(MeterRegistry.class, SimpleMeterRegistry::new).run(ctx -> {
            new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class))
                    .execute(s -> ctx.getBean(QaechiOutbox.class).request(REQUEST));
            db.deleteRows = 3;
            ctx.getBean(OutboxPurger.class).purge();
            MeterRegistry registry = ctx.getBean(MeterRegistry.class);
            assertThat(registry.get("qaechi.outbox.requests").tag("topic", Topics.JOBS).counter().count())
                    .isEqualTo(1);
            assertThat(registry.get("qaechi.outbox.purged").counter().count()).isEqualTo(3);
        });
    }

    @Test
    void traceparentOfTheCurrentSpan() {
        runner().withBean(Tracer.class, SimpleTracer::new).run(ctx -> {
            SimpleTracer tracer = (SimpleTracer) ctx.getBean(Tracer.class);
            Span span = tracer.nextSpan().name("upload").start();
            Tracer.SpanInScope scope = tracer.withSpan(span);
            try {
                new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class))
                        .execute(s -> ctx.getBean(QaechiOutbox.class).request(REQUEST));
            } finally {
                scope.close();
                span.end();
            }
            String formatted = Traceparents.format(span.context());
            // The outbox writes a valid traceparent as is and leaves anything else out.
            String expected = formatted != null && formatted.matches("00-[0-9a-f]{32}-[0-9a-f]{16}-0[01]")
                    ? formatted : "null";
            assertThat(db.log.get(0)).endsWith(", " + expected + "]");
        });
    }

    @Test
    void traceparentFormat() {
        SimpleTraceContext c = new SimpleTraceContext();
        c.setTraceId("0af7651916cd43dd8448eb211c80319c");
        c.setSpanId("b7ad6b7169203331");
        c.setSampled(true);
        assertThat(Traceparents.format(c)).isEqualTo("00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01");
        c.setTraceId("8448eb211c80319c");
        c.setSampled(null);
        assertThat(Traceparents.format(c)).isEqualTo("00-00000000000000008448eb211c80319c-b7ad6b7169203331-00");
        c.setTraceId("");
        assertThat(Traceparents.format(c)).isNull();
    }

    @Configuration(proxyBeanMethods = false)
    static class Recorder implements QaechiOutboxListener {
        final List<String> requested = new ArrayList<>();
        final List<Long> purged = new ArrayList<>();

        @Override
        public void requested(String jobId, String topic) {
            requested.add(jobId + " " + topic);
        }

        @Override
        public void purged(long rows) {
            purged.add(rows);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class OwnOutbox {
        @Bean
        Outbox ownOutbox() {
            return Outbox.builder().table("own_outbox").build();
        }
    }
}
