package io.github.qaechi.client.autoconfigure;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the qaechi-parser client, {@code qaechi.parser.*}.
 *
 * @param url            where the parser listens
 * @param token          the shared token, {@code QAECHI_INTERNAL_TOKEN} of the parser. Without
 *                       it no client is created
 * @param connectTimeout time to open a connection
 * @param requestTimeout time for one request
 * @param pollInterval   time between polls while waiting for a job
 * @param jobTimeout     how long {@code waitFor} and {@code extract} wait for a job
 */
@ConfigurationProperties("qaechi.parser")
public record QaechiClientProperties(
        @DefaultValue("http://127.0.0.1:3100") URI url,
        String token,
        @DefaultValue("10s") Duration connectTimeout,
        @DefaultValue("30s") Duration requestTimeout,
        @DefaultValue("500ms") Duration pollInterval,
        @DefaultValue("10m") Duration jobTimeout) {

    @Override
    public String toString() {
        return "QaechiClientProperties[url=" + url + ", token=" + (token == null ? "null" : "***")
                + ", connectTimeout=" + connectTimeout + ", requestTimeout=" + requestTimeout
                + ", pollInterval=" + pollInterval + ", jobTimeout=" + jobTimeout + "]";
    }
}
