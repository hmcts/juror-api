package uk.gov.hmcts.juror.api.config.ratelimit;

import io.lettuce.core.api.StatefulConnection;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SuppressWarnings("PMD.AvoidUsingHardCodedIP")
class RateLimitRedisITest {
    private static final int REDIS_PORT = 6379;
    private static final String JUROR_DETAILS_PATH = "/api/v1/moj/juror-record/detail/641600090/416";

    @Container
    private static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
        .withExposedPorts(REDIS_PORT);

    @Test
    @SuppressWarnings("PMD.UnitTestShouldIncludeAssert") // Assertions run inside the context callbacks.
    void sharesLimitsAcrossApiInstancesAndKeepsClientBucketsIndependent() {
        ApplicationContextRunner runner = enabledContext();
        runner.run(first -> runner.run(second -> {
            FilterRegistrationBean<?> firstRegistration =
                first.getBean("rateLimitFilter", FilterRegistrationBean.class);
            FilterRegistrationBean<?> secondRegistration =
                second.getBean("rateLimitFilter", FilterRegistrationBean.class);
            assertThat(firstRegistration.getUrlPatterns()).containsExactly("/api/v1/*");

            assertThat(get(firstRegistration, "192.0.2.1", "192.0.2.2").getStatus()).isEqualTo(204);

            MockHttpServletResponse rejected = get(secondRegistration, "192.0.2.1", "192.0.2.3");
            assertThat(rejected.getStatus()).isEqualTo(429);
            assertThat(Long.parseLong(rejected.getHeader(HttpHeaders.RETRY_AFTER))).isBetween(1L, 3600L);

            assertThat(get(secondRegistration, "192.0.2.2", "192.0.2.3").getStatus()).isEqualTo(204);
        }));
    }

    @Test
    void returnsServiceUnavailableWhenRedisConnectionIsLost() {
        enabledContext().run(context -> {
            FilterRegistrationBean<?> registration = context.getBean("rateLimitFilter", FilterRegistrationBean.class);
            context.getBean("rateLimitRedisConnection", StatefulConnection.class).close();

            MockHttpServletResponse response = get(registration, "192.0.2.1", "192.0.2.2");
            assertThat(response.getStatus()).isEqualTo(503);
            assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isNull();
        });
    }

    @Test
    void startsWithoutRedisWhenDisabled() {
        new ApplicationContextRunner().withUserConfiguration(RateLimitConfiguration.class)
            .run(context -> assertThat(context)
                .hasNotFailed()
                .doesNotHaveBean("rateLimitRedisClient")
                .doesNotHaveBean("rateLimitFilter"));
    }

    private ApplicationContextRunner enabledContext() {
        return new ApplicationContextRunner()
            .withUserConfiguration(RateLimitConfiguration.class)
            .withPropertyValues(
                "rate-limit.enabled=true",
                "rate-limit.redis-url=redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(REDIS_PORT),
                "rate-limit.capacity=1",
                "rate-limit.refill-period=1h",
                "rate-limit.redis-timeout=2s"
            );
    }

    private MockHttpServletResponse get(FilterRegistrationBean<?> registration, String address, String forwardedFor)
        throws IOException, ServletException {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", JUROR_DETAILS_PATH);
        request.setRemoteAddr(address);
        request.addHeader("X-Forwarded-For", forwardedFor);
        MockHttpServletResponse response = new MockHttpServletResponse();
        registration.getFilter().doFilter(request, response, (incoming, outgoing) -> response.setStatus(204));
        return response;
    }
}
