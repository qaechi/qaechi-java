package io.github.qaechi.client.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.qaechi.client.QaechiClient;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

class QaechiClientAutoConfigurationTest {

    final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(QaechiClientAutoConfiguration.class));

    @Test
    void clientFromProperties() {
        runner.withPropertyValues("qaechi.parser.url=http://parser:3100/", "qaechi.parser.token=secret",
                        "qaechi.parser.job-timeout=2m", "qaechi.parser.poll-interval=1s")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(QaechiClient.class);
                    assertThat(ctx.getBean(QaechiClient.class).baseUrl()).isEqualTo(URI.create("http://parser:3100"));
                    QaechiClientProperties p = ctx.getBean(QaechiClientProperties.class);
                    assertThat(p.jobTimeout()).isEqualTo(Duration.ofMinutes(2));
                    assertThat(p.pollInterval()).isEqualTo(Duration.ofSeconds(1));
                    assertThat(p.requestTimeout()).isEqualTo(Duration.ofSeconds(30));
                    assertThat(p.toString()).doesNotContain("secret");
                });
    }

    @Test
    void defaults() {
        runner.withPropertyValues("qaechi.parser.token=secret").run(ctx -> {
            assertThat(ctx.getBean(QaechiClient.class).baseUrl()).isEqualTo(URI.create("http://127.0.0.1:3100"));
            QaechiClientProperties p = ctx.getBean(QaechiClientProperties.class);
            assertThat(p.connectTimeout()).isEqualTo(Duration.ofSeconds(10));
            assertThat(p.pollInterval()).isEqualTo(Duration.ofMillis(500));
            assertThat(p.jobTimeout()).isEqualTo(Duration.ofMinutes(10));
        });
    }

    @Test
    void noTokenNoClient() {
        runner.run(ctx -> assertThat(ctx).hasNotFailed().doesNotHaveBean(QaechiClient.class));
    }

    @Test
    void blankTokenFailsAtStartup() {
        runner.withPropertyValues("qaechi.parser.token=").run(ctx -> assertThat(ctx).hasFailed()
                .getFailure().rootCause().hasMessageContaining("token is not set"));
    }

    @Test
    void ownClientWins() {
        runner.withPropertyValues("qaechi.parser.token=secret").withUserConfiguration(Own.class)
                .run(ctx -> assertThat(ctx.getBean(QaechiClient.class).baseUrl())
                        .isEqualTo(URI.create("http://own:1")));
    }

    @Test
    void customizersRunInOrder() {
        runner.withPropertyValues("qaechi.parser.token=secret").withUserConfiguration(Customizers.class)
                .run(ctx -> assertThat(ctx.getBean("calls")).isEqualTo(List.of("first", "second")));
    }

    @Configuration(proxyBeanMethods = false)
    static class Own {
        @Bean
        QaechiClient own() {
            return QaechiClient.builder(URI.create("http://own:1")).token("t").build();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Customizers {
        @Bean
        List<String> calls() {
            return new ArrayList<>();
        }

        @Bean
        @Order(2)
        QaechiClientBuilderCustomizer second(List<String> calls) {
            return b -> calls.add("second");
        }

        @Bean
        @Order(1)
        QaechiClientBuilderCustomizer first(List<String> calls) {
            return b -> {
                calls.add("first");
                b.httpClient(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build());
            };
        }
    }
}
