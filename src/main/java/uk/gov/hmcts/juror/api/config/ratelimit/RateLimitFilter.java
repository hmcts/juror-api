package uk.gov.hmcts.juror.api.config.ratelimit;

import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.BucketExceptions.BucketExecutionException;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.lettuce.core.RedisException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

final class RateLimitFilter extends OncePerRequestFilter {
    private final ProxyManager<String> buckets;
    private final BucketConfiguration configuration;
    private final String keyPrefix;

    RateLimitFilter(ProxyManager<String> buckets, BucketConfiguration configuration, String keyPrefix) {
        super();
        this.buckets = buckets;
        this.configuration = configuration;
        this.keyPrefix = keyPrefix;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        ConsumptionProbe probe;
        try {
            probe = buckets.getProxy(keyPrefix + request.getRemoteAddr(), () -> configuration)
                .tryConsumeAndReturnRemaining(1);
        } catch (RedisException | BucketExecutionException exception) {
            writeError(response, HttpStatus.SERVICE_UNAVAILABLE, "Rate limiter unavailable");
            return;
        }

        if (probe.isConsumed()) {
            chain.doFilter(request, response);
            return;
        }

        long waitNanos = probe.getNanosToWaitForRefill();
        long retryAfter = Math.ceilDiv(waitNanos, TimeUnit.SECONDS.toNanos(1));
        response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, retryAfter)));
        writeError(response, HttpStatus.TOO_MANY_REQUESTS, "Too many requests");
    }

    private void writeError(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"message\":\"" + message + "\"}");
    }
}
