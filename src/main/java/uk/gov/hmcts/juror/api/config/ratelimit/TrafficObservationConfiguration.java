package uk.gov.hmcts.juror.api.config.ratelimit;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.SocketOptions;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "rate-limit", name = "observe-only", havingValue = "true")
@EnableConfigurationProperties({RateLimitProperties.class, SecurityFilterProperties.class})
public class TrafficObservationConfiguration {

    @Bean(destroyMethod = "shutdown")
    RedisClient trafficObservationRedisClient(RateLimitProperties properties) {
        RedisClient client = RateLimitConfiguration.createRedisClient(properties);
        client.setOptions(ClientOptions.builder()
            .socketOptions(SocketOptions.builder().connectTimeout(properties.redisTimeout()).build())
            .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
            .build());
        return client;
    }

    @Bean(initMethod = "start", destroyMethod = "close")
    RedisTrafficObserver redisTrafficObserver(RedisClient trafficObservationRedisClient) {
        return new RedisTrafficObserver(trafficObservationRedisClient, Clock.systemUTC());
    }

    @Bean
    FilterRegistrationBean<Filter> trafficObservationFilter(
        RedisTrafficObserver observer, SecurityFilterProperties securityFilterProperties
    ) {
        Filter observationFilter = (request, response, chain) -> {
            observer.record((HttpServletRequest) request);
            chain.doFilter(request, response);
        };
        FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<>(observationFilter);
        registration.addUrlPatterns("/api/v1/*");
        registration.setDispatcherTypes(DispatcherType.REQUEST);
        registration.setOrder(securityFilterProperties.getOrder() - 1);
        return registration;
    }
}
