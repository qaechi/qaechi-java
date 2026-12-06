package io.github.qaechi.outbox.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.qaechi.contracts.ResultEvent;
import io.github.qaechi.outbox.Outbox;
import io.github.qaechi.outbox.spring.QaechiResultListener;
import io.github.qaechi.outbox.spring.ResultEventDeserializer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.errors.SerializationException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;

class QaechiResultListenerTest {

    static ResultEvent event(String jobId) {
        return new ResultEvent(null, jobId, "d", "contract", ResultEvent.SUCCEEDED, "r-1", null, null, null, null,
                null, 1, null);
    }

    @QaechiResultListener(groupId = "contracts")
    void onResult(ResultEvent event) {
    }

    @Test
    void isAKafkaListenerOnTheResultTopic() throws Exception {
        KafkaListener l = AnnotatedElementUtils.findMergedAnnotation(
                getClass().getDeclaredMethod("onResult", ResultEvent.class), KafkaListener.class);
        assertThat(l).isNotNull();
        assertThat(l.groupId()).isEqualTo("contracts");
        assertThat(l.topics()).containsExactly("${qaechi.outbox.results.topic:qaechi.parse.results}");
        assertThat(l.containerFactory()).isEqualTo(QaechiResultListener.CONTAINER_FACTORY);
    }

    @Test
    void containerFactoryReusesBootsConsumerSettings() {
        ConsumerFactory<String, String> boots = new DefaultKafkaConsumerFactory<>(
                Map.of(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "kafka:9092"));
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(QaechiResultListenerAutoConfiguration.class))
                .withBean(ConsumerFactory.class, () -> boots)
                .run(ctx -> {
                    ConcurrentKafkaListenerContainerFactory<?, ?> factory = ctx.getBean(
                            QaechiResultListener.CONTAINER_FACTORY, ConcurrentKafkaListenerContainerFactory.class);
                    Map<String, Object> config = factory.getConsumerFactory().getConfigurationProperties();
                    assertThat(config).containsEntry(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "kafka:9092")
                            .containsEntry(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
                });
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(QaechiResultListenerAutoConfiguration.class))
                .run(ctx -> assertThat(ctx).hasNotFailed()
                        .doesNotHaveBean(QaechiResultListener.CONTAINER_FACTORY));
    }

    @Test
    void anOffsetResetOfTheApplicationWins() {
        ConsumerFactory<String, String> boots = new DefaultKafkaConsumerFactory<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "kafka:9092",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest"));
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(QaechiResultListenerAutoConfiguration.class))
                .withBean(ConsumerFactory.class, () -> boots)
                .run(ctx -> {
                    ConcurrentKafkaListenerContainerFactory<?, ?> factory = ctx.getBean(
                            QaechiResultListener.CONTAINER_FACTORY, ConcurrentKafkaListenerContainerFactory.class);
                    assertThat(factory.getConsumerFactory().getConfigurationProperties())
                            .containsEntry(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest");
                });
    }

    @Test
    void ownOnlyDiscardsOtherApplicationsJobs() {
        var filter = QaechiResultListenerAutoConfiguration.ownOnly(
                Outbox.builder().jobIdPrefix("qo-contracts-").build());
        assertThat(filter.filter(new ConsumerRecord<>("t", 0, 0, "d", event("qo-contracts-1")))).isFalse();
        assertThat(filter.filter(new ConsumerRecord<>("t", 0, 1, "d", event("qo-billing-1")))).isTrue();
        assertThat(filter.filter(new ConsumerRecord<>("t", 0, 2, "d", event("api-job")))).isTrue();
        assertThat(filter.filter(new ConsumerRecord<String, ResultEvent>("t", 0, 3, "d", null))).isFalse();
    }

    @Test
    void deserializer() {
        try (ResultEventDeserializer d = new ResultEventDeserializer()) {
            ResultEvent e = d.deserialize("qaechi.parse.results", """
                    {"specVersion": "1", "jobId": "qo-1", "documentId": "d", "docType": "t", "status": "failed",
                     "errorCode": "timeout", "attempts": 3, "addedLater": 1}""".getBytes(StandardCharsets.UTF_8));
            assertThat(e.jobId()).isEqualTo("qo-1");
            assertThat(e.knownErrorCode()).isEqualTo("timeout");
            assertThat(d.deserialize("t", null)).isNull();
            assertThatThrownBy(() -> d.deserialize("t", "nope".getBytes(StandardCharsets.UTF_8)))
                    .isInstanceOf(SerializationException.class);
            assertThatThrownBy(() -> d.deserialize("t", "{\"specVersion\": \"2\"}".getBytes(StandardCharsets.UTF_8)))
                    .isInstanceOf(SerializationException.class);
        }
    }
}
