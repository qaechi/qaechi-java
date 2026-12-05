package io.github.qaechi.client.autoconfigure;

import io.github.qaechi.client.QaechiClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * A {@link QaechiClient} bean when {@code qaechi.parser.token} is set and the application has no
 * client of its own.
 */
@AutoConfiguration
@ConditionalOnClass(QaechiClient.class)
@EnableConfigurationProperties(QaechiClientProperties.class)
public class QaechiClientAutoConfiguration {

    /** Created by Spring. */
    public QaechiClientAutoConfiguration() {
    }

    /**
     * The client.
     *
     * @param properties  {@code qaechi.parser.*}
     * @param customizers changes to the builder, in order
     * @return the client
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "qaechi.parser", name = "token")
    public QaechiClient qaechiClient(QaechiClientProperties properties,
                                     ObjectProvider<QaechiClientBuilderCustomizer> customizers) {
        QaechiClient.Builder builder = QaechiClient.builder(properties.url())
                .token(properties.token())
                .connectTimeout(properties.connectTimeout())
                .requestTimeout(properties.requestTimeout())
                .pollInterval(properties.pollInterval())
                .jobTimeout(properties.jobTimeout());
        customizers.orderedStream().forEach(c -> c.customize(builder));
        return builder.build();
    }
}
