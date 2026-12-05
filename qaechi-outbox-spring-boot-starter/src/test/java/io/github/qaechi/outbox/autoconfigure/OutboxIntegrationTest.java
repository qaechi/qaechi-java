package io.github.qaechi.outbox.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;

import com.zaxxer.hikari.HikariDataSource;
import io.github.qaechi.contracts.FieldSpec;
import io.github.qaechi.contracts.JobMessage;
import io.github.qaechi.contracts.JobRequest;
import io.github.qaechi.contracts.ResultEvent;
import io.github.qaechi.contracts.Topics;
import io.github.qaechi.outbox.spring.QaechiOutbox;
import io.github.qaechi.outbox.spring.QaechiResultListener;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/**
 * The starter in an application on real PostgreSQL and Kafka: the outbox row commits and rolls
 * back with the application's own row, and result listeners get their own events only. Skipped
 * where Docker is not available.
 */
@Testcontainers(disabledWithoutDocker = true)
class OutboxIntegrationTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:19.0-alpine");

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0");

    static final JobRequest REQUEST = JobRequest.builder("contract-7", "c/7.pdf", "contract")
            .field("party", FieldSpec.TEXT).build();

    ApplicationContextRunner app() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class,
                        DataSourceTransactionManagerAutoConfiguration.class, KafkaAutoConfiguration.class,
                        QaechiOutboxAutoConfiguration.class, QaechiResultListenerAutoConfiguration.class))
                .withPropertyValues(
                        "spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                        "spring.datasource.username=" + POSTGRES.getUsername(),
                        "spring.datasource.password=" + POSTGRES.getPassword(),
                        "spring.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers(),
                        "spring.kafka.consumer.auto-offset-reset=earliest",
                        "qaechi.outbox.initialize-schema=always",
                        "qaechi.outbox.job-id-prefix=qo-contracts-");
    }

    @Test
    void outboxRowCommitsAndRollsBackWithTheApplicationsRow() {
        app().run(ctx -> {
            assertThat(ctx.getBean(DataSource.class)).isInstanceOf(HikariDataSource.class);
            JdbcClient jdbc = JdbcClient.create(ctx.getBean(DataSource.class));
            jdbc.sql("CREATE TABLE IF NOT EXISTS contracts (id text PRIMARY KEY, parse_job_id text)").update();
            jdbc.sql("DELETE FROM contracts").update();
            jdbc.sql("DELETE FROM qaechi_outbox").update();
            QaechiOutbox outbox = ctx.getBean(QaechiOutbox.class);
            TransactionTemplate tx = new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class));

            String jobId = tx.execute(s -> {
                String id = outbox.request(REQUEST);
                jdbc.sql("INSERT INTO contracts VALUES ('c-7', ?)").param(id).update();
                return id;
            });
            tx.executeWithoutResult(s -> {
                outbox.request(REQUEST);
                jdbc.sql("INSERT INTO contracts VALUES ('c-8', 'x')").update();
                s.setRollbackOnly();
            });

            assertThat(jdbc.sql("SELECT parse_job_id FROM contracts").query(String.class).list())
                    .containsExactly(jobId);
            Map<String, Object> row = jdbc.sql("SELECT aggregatetype, aggregateid, type, payload::text AS payload "
                    + "FROM qaechi_outbox").query().singleRow();
            assertThat(row).containsEntry("aggregatetype", Topics.JOBS).containsEntry("aggregateid", "contract-7")
                    .containsEntry("type", "JobMessage");
            JobMessage stored = JsonMapper.builder().build().readValue((String) row.get("payload"), JobMessage.class);
            assertThat(stored).isEqualTo(JobMessage.of(jobId, REQUEST));

            jdbc.sql("UPDATE qaechi_outbox SET created_at = now() - interval '8 days'").update();
            assertThat(ctx.getBean(OutboxPurger.class).purge()).isEqualTo(1);
        });
    }

    @Test
    void resultListenerGetsItsOwnEventsOnly() {
        String topic = "results-" + System.nanoTime();
        app().withPropertyValues("qaechi.outbox.results.topic=" + topic).withUserConfiguration(Listener.class)
                .run(ctx -> {
                    try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                            ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                            ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                            ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class))) {
                        for (String value : List.of(event("qo-billing-1"), "not json", event("qo-contracts-1"),
                                event("api-2"), event("qo-contracts-2"))) {
                            producer.send(new ProducerRecord<>(topic, "d", value)).get();
                        }
                    }
                    BlockingQueue<ResultEvent> got = ctx.getBean(Listener.class).events;
                    assertThat(got.poll(60, TimeUnit.SECONDS)).extracting(ResultEvent::jobId)
                            .isEqualTo("qo-contracts-1");
                    assertThat(got.poll(30, TimeUnit.SECONDS)).extracting(ResultEvent::jobId)
                            .isEqualTo("qo-contracts-2");
                    assertThat(got.poll(Duration.ofSeconds(2).toMillis(), TimeUnit.MILLISECONDS)).isNull();
                });
    }

    static String event(String jobId) {
        return "{\"specVersion\":\"1\",\"jobId\":\"" + jobId + "\",\"documentId\":\"d\",\"docType\":\"contract\","
                + "\"status\":\"succeeded\",\"resultId\":\"r-" + jobId + "\",\"attempts\":1}";
    }

    @Configuration(proxyBeanMethods = false)
    static class Listener {
        final BlockingQueue<ResultEvent> events = new LinkedBlockingQueue<>();

        @QaechiResultListener(groupId = "contracts-it")
        void onResult(ResultEvent event) {
            events.add(event);
        }
    }
}
