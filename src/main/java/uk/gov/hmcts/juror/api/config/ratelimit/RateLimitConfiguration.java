package uk.gov.hmcts.juror.api.config.ratelimit;

import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.redis.lettuce.Bucket4jLettuce;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.Assert;

import java.time.Duration;

@Slf4j
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "rate-limit", name = "enabled", havingValue = "true")
@ConditionalOnProperty(prefix = "rate-limit", name = "observe-only",
    havingValue = "false", matchIfMissing = true)
@EnableConfigurationProperties({RateLimitProperties.class, SecurityFilterProperties.class})
public class RateLimitConfiguration {

    @Bean(destroyMethod = "shutdown")
    RedisClient rateLimitRedisClient(RateLimitProperties properties) {
        return createRedisClient(properties);
    }

    static RedisClient createRedisClient(RateLimitProperties properties) {
        Duration timeout = properties.redisTimeout();
        Assert.isTrue(timeout != null && timeout.toMillis() > 0,
            "rate-limit.redis-timeout must be at least 1ms");
        RedisURI uri = RedisURI.create(properties.redisUrl());
        uri.setTimeout(timeout);
        return RedisClient.create(uri);
    }

    @Bean(destroyMethod = "close")
    StatefulRedisConnection<String, byte[]> rateLimitRedisConnection(RedisClient rateLimitRedisClient) {
        return rateLimitRedisClient.connect(RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE));
    }

    @Bean
    FilterRegistrationBean<RateLimitFilter> rateLimitFilter(
        StatefulRedisConnection<String, byte[]> rateLimitRedisConnection,
        RateLimitProperties properties, SecurityFilterProperties securityFilterProperties
    ) {
        ProxyManager<String> buckets = Bucket4jLettuce.casBasedBuilder(rateLimitRedisConnection)
            .requestTimeout(properties.redisTimeout())
            .expirationAfterWrite(ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(
                Duration.ofSeconds(10)))
            .build();
        BucketConfiguration configuration = BucketConfiguration.builder()
            .addLimit(limit -> limit.capacity(properties.capacity())
                .refillGreedy(properties.capacity(), properties.refillPeriod()))
            .build();
        String keyPrefix = "juror-api:rate-limit:" + properties.capacity() + ":" + properties.refillPeriod() + ":";
        FilterRegistrationBean<RateLimitFilter> registration =
            new FilterRegistrationBean<>(new RateLimitFilter(buckets, configuration, keyPrefix));
        registration.addUrlPatterns("/api/v1/*");
        registration.setOrder(securityFilterProperties.getOrder() - 1);
        log.info("Redis-backed API rate limiting enabled (capacity={}, refill period={})",
            properties.capacity(), properties.refillPeriod());
        return registration;
    }
}
