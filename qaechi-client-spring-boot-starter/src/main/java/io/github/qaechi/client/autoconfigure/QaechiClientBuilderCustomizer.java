package io.github.qaechi.client.autoconfigure;

import io.github.qaechi.client.QaechiClient;

/**
 * Changes the {@link QaechiClient.Builder} before the auto-configured client is built, for
 * example to give it your own {@link java.net.http.HttpClient}. Customizers run in
 * {@link org.springframework.core.Ordered order}.
 */
@FunctionalInterface
public interface QaechiClientBuilderCustomizer {

    /**
     * Customize the builder.
     *
     * @param builder the builder, already set from {@link QaechiClientProperties}
     */
    void customize(QaechiClient.Builder builder);
}
