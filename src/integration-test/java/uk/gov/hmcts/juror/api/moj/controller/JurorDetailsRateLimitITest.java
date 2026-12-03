package uk.gov.hmcts.juror.api.moj.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.RequestEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.utility.DockerImageName;
import uk.gov.hmcts.juror.api.AbstractIntegrationTest;
import uk.gov.hmcts.juror.api.moj.controller.response.JurorDetailsResponseDto;

import java.net.URI;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "rate-limit.enabled=true",
    "rate-limit.capacity=1",
    "rate-limit.refill-period=1h",
    "rate-limit.redis-timeout=2s"
})
class JurorDetailsRateLimitITest extends AbstractIntegrationTest {
    private static final int REDIS_PORT = 6379;

    @Container
    private static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
        .withExposedPorts(REDIS_PORT);

    @Autowired
    private TestRestTemplate template;

    @DynamicPropertySource
    static void configureRedis(DynamicPropertyRegistry registry) {
        registry.add("rate-limit.redis-url",
            () -> "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(REDIS_PORT));
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/JurorRecordController_jurorDetailRequestCourtOnly.sql"})
    void rejectsJurorDetailsRequestWhenClientBucketIsEmpty() {
        // The default Apache client can retry 429 responses after the Retry-After delay.
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory();
        requestFactory.setReadTimeout(Duration.ofSeconds(10));
        template.getRestTemplate().setRequestFactory(requestFactory);

        RequestEntity<Void> request = RequestEntity
            .get(URI.create("/api/v1/moj/juror-record/detail/641600090/416"))
            .header(HttpHeaders.AUTHORIZATION, createJwtBureau("BUREAU_USER"))
            .build();

        ResponseEntity<JurorDetailsResponseDto> allowed = template.exchange(request, JurorDetailsResponseDto.class);
        assertThat(allowed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(allowed.getBody()).isNotNull();

        ResponseEntity<String> rejected = template.exchange(request, String.class);
        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(rejected.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(Long.parseLong(rejected.getHeaders().getFirst(HttpHeaders.RETRY_AFTER))).isBetween(1L, 3600L);
    }
}
