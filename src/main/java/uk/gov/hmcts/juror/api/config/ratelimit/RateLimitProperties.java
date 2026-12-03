package uk.gov.hmcts.juror.api.config.ratelimit;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("rate-limit")
public record RateLimitProperties(@NotBlank String redisUrl, @Positive long capacity, Duration refillPeriod,
                                  Duration redisTimeout) {

    @Override
    public String toString() {
        return "RateLimitProperties[capacity=" + capacity + ", refillPeriod=" + refillPeriod
            + ", redisTimeout=" + redisTimeout + "]";
    }
}
