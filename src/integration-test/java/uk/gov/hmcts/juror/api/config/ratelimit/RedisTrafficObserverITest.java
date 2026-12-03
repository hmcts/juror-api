package uk.gov.hmcts.juror.api.config.ratelimit;

import io.lettuce.core.RedisClient;
import io.lettuce.core.api.StatefulRedisConnection;
import jakarta.servlet.Filter;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class RedisTrafficObserverITest {
    private static final int REDIS_PORT = 6379;
    private static final Instant MINUTE_START = Instant.parse("2026-11-30T18:45:00Z");
    private static final String PNC_PATH = "/api/v1/moj/juror-record/pnc/123456789";
    private static final String COMMS_PATH = "/api/v1/bureau/cron";

    @Container
    private static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
        .withExposedPorts(REDIS_PORT);

    @Test
    void aggregatesReplicasAndPublishesRollingPeaks(CapturedOutput output) throws IOException, ServletException {
        RedisClient client = RedisClient.create(redisUrl());
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(MINUTE_START.minusSeconds(2));
        try (RedisTrafficObserver first = new RedisTrafficObserver(client, clock);
             RedisTrafficObserver second = new RedisTrafficObserver(client, clock);
             StatefulRedisConnection<String, String> connection = client.connect()) {
            Filter firstFilter = filter(first).getFilter();
            Filter secondFilter = filter(second).getFilter();

            assertThat(call(firstFilter, "PATCH", PNC_PATH)).isEqualTo(204);
            assertThat(call(secondFilter, "GET", COMMS_PATH)).isEqualTo(204);
            when(clock.instant()).thenReturn(MINUTE_START.plusSeconds(1));
            first.collect();
            second.collect();
            assertThat(call(firstFilter, "PATCH", PNC_PATH)).isEqualTo(204);
            assertThat(call(secondFilter, "PATCH", PNC_PATH)).isEqualTo(204);
            assertThat(call(secondFilter, "GET", "/api/v1/moj/juror-record/detail/123456789/416")).isEqualTo(204);

            when(clock.instant()).thenReturn(MINUTE_START.plusSeconds(2));
            first.collect();
            second.collect();

            when(clock.instant()).thenReturn(MINUTE_START.plusSeconds(70));
            second.collect();
            first.collect();

            long minute = MINUTE_START.getEpochSecond() / 60;
            Map<String, String> counts = connection.sync().hgetall(RedisTrafficObserver.countsKey(minute));
            assertThat(counts).containsEntry("1:TOTAL", "3")
                .containsEntry("1:PNC", "2").containsEntry("1:OTHER", "1");
            assertThat(connection.sync().ttl(RedisTrafficObserver.countsKey(minute))).isPositive();
            assertThat(TrafficPeaks.calculate(TrafficWorkload.TOTAL,
                connection.sync().hgetall(RedisTrafficObserver.countsKey(minute - 1)), counts))
                .isEqualTo(new TrafficPeaks(3, 3, 5, 5));
            assertThat(output).containsOnlyOnce("API traffic observation minute=2026-11-30T18:45:00Z"
                + " workload=TOTAL requests=3 peak1s=3 peak10s=5 peak60s=5");
        } finally {
            client.shutdown();
        }
    }

    @Test
    void observeOnlyTakesPrecedenceAndContinuesWhenRedisRejectsConnection(CapturedOutput output) {
        String rejectedRedisUrl = redisUrl().replace("redis://", "redis://unknown:synthetic-local-only@");
        new ApplicationContextRunner()
            .withUserConfiguration(RateLimitConfiguration.class, TrafficObservationConfiguration.class)
            .withPropertyValues("rate-limit.enabled=true", "rate-limit.observe-only=true",
                "rate-limit.redis-url=" + rejectedRedisUrl, "rate-limit.capacity=1",
                "rate-limit.refill-period=1h", "rate-limit.redis-timeout=100ms")
            .run(context -> {
                assertThat(context).hasNotFailed().doesNotHaveBean("rateLimitFilter");
                FilterRegistrationBean<?> registration =
                    context.getBean("trafficObservationFilter", FilterRegistrationBean.class);
                assertThat(registration.getUrlPatterns()).containsExactly("/api/v1/*");
                Filter filter = registration.getFilter();
                assertThat(call(filter, "PATCH", PNC_PATH)).isEqualTo(204);
                await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                    assertThat(output).contains("Redis API traffic observation unavailable"));
                assertThat(call(filter, "PATCH", PNC_PATH)).isEqualTo(204);
            });
    }

    private FilterRegistrationBean<Filter> filter(RedisTrafficObserver observer) {
        return new TrafficObservationConfiguration().trafficObservationFilter(observer, new SecurityFilterProperties());
    }

    private int call(Filter filter, String method, String path) throws IOException, ServletException {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (incoming, outgoing) -> response.setStatus(204));
        return response.getStatus();
    }

    private static String redisUrl() {
        return "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(REDIS_PORT);
    }
}
