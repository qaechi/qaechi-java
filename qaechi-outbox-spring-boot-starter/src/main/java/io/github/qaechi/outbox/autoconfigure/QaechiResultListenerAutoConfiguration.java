package io.github.qaechi.outbox.autoconfigure;

import io.github.qaechi.contracts.ResultEvent;
import io.github.qaechi.outbox.Outbox;
import io.github.qaechi.outbox.spring.QaechiResultListener;
import io.github.qaechi.outbox.spring.ResultEventDeserializer;
import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.adapter.RecordFilterStrategy;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;

/**
 * The listener container factory of {@link QaechiResultListener}: the consumer settings of
 * Spring Boot's consumer factory ({@code spring.kafka.*}, connection details, SSL), values read as {@link ResultEvent}, and, with
 * {@code qaechi.outbox.results.own-only}, only events for this application's job IDs.
 *
 * <p>A new consumer group starts at the earliest offset unless {@code auto.offset.reset} is set
 * ({@code spring.kafka.consumer.auto-offset-reset}): with Kafka's {@code latest}, a result published
 * before the listener first joins its group (a first deploy, a fast first job) would be skipped.
 * Replays are safe, since events arrive at least once anyway and the listener only gets its own.
 */
@AutoConfiguration(after = {KafkaAutoConfiguration.class, QaechiOutboxAutoConfiguration.class})
@ConditionalOnClass(ConcurrentKafkaListenerContainerFactory.class)
@ConditionalOnBean(ConsumerFactory.class)
@EnableConfigurationProperties(QaechiOutboxProperties.class)
public class QaechiResultListenerAutoConfiguration {

    /** Created by Spring. */
    public QaechiResultListenerAutoConfiguration() {
    }

    /**
     * The container factory {@code @QaechiResultListener} methods use.
     *
     * @param consumers  Spring Boot's consumer factory, whose settings are reused
     * @param properties {@code qaechi.outbox.*}
     * @param outbox     the outbox, to tell this application's job IDs; without it every event passes
     * @return the factory
     */
    @Bean(name = QaechiResultListener.CONTAINER_FACTORY)
    @ConditionalOnMissingBean(name = QaechiResultListener.CONTAINER_FACTORY)
    public ConcurrentKafkaListenerContainerFactory<String, ResultEvent> qaechiResultListenerContainerFactory(
            ConsumerFactory<?, ?> consumers, QaechiOutboxProperties properties, ObjectProvider<Outbox> outbox) {
        Map<String, Object> config = new HashMap<>(consumers.getConfigurationProperties());
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        config.putIfAbsent(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        DefaultKafkaConsumerFactory<String, ResultEvent> events = new DefaultKafkaConsumerFactory<>(config,
                new StringDeserializer(), new ErrorHandlingDeserializer<>(new ResultEventDeserializer()));
        ConcurrentKafkaListenerContainerFactory<String, ResultEvent> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(events);
        Outbox own = outbox.getIfAvailable();
        if (properties.results().ownOnly() && own != null) {
            factory.setRecordFilterStrategy(ownOnly(own));
        }
        return factory;
    }

    /** Discards (returns true for) events of job IDs another application made. */
    static RecordFilterStrategy<String, ResultEvent> ownOnly(Outbox own) {
        return r -> r.value() != null && !own.owns(r.value().jobId());
    }
}
