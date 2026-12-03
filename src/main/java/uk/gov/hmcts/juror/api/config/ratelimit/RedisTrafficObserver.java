package uk.gov.hmcts.juror.api.config.ratelimit;

import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisException;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.SetArgs;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Slf4j
final class RedisTrafficObserver implements AutoCloseable {
    private static final int MINUTE_SECONDS = 60;
    private static final int REPORT_DELAY_SECONDS = 10;
    private static final long RETENTION_SECONDS = Duration.ofDays(7).toSeconds();
    private static final String KEY_PREFIX = "juror-api:traffic-observation:";
    private static final TrafficWorkload[] WORKLOADS = TrafficWorkload.values();

    // A batch marker keeps increments idempotent if a command is replayed after reconnect.
    private static final String STORE_COUNTS = """
        if redis.call('HSETNX', KEYS[1], ARGV[1], '1') == 0 then return 0 end
        for i = 3, #ARGV, 2 do
            if ARGV[i + 1] ~= '0' then
                redis.call('HINCRBY', KEYS[1], ARGV[i], ARGV[i + 1])
            end
        end
        redis.call('EXPIRE', KEYS[1], ARGV[2])
        return 1
        """;

    private final RedisClient client;
    private final Clock clock;
    private final String instanceId = UUID.randomUUID().toString();
    private final ThreadPoolTaskScheduler worker = new ThreadPoolTaskScheduler();
    private final TrafficObservationBuffer buffer;

    private StatefulRedisConnection<String, String> connection;
    private long unreportedMinute;
    private boolean redisUnavailable;

    RedisTrafficObserver(RedisClient client, Clock clock) {
        this.client = client;
        this.clock = clock;
        this.buffer = new TrafficObservationBuffer(clock);
        this.unreportedMinute = minuteOf(clock.instant().getEpochSecond());
    }

    void start() {
        log.info("Redis API traffic observation enabled");
        worker.setThreadNamePrefix("api-traffic-observer-");
        worker.setAwaitTerminationSeconds(2);
        worker.initialize();
        worker.scheduleWithFixedDelay(this::collect, Duration.ofSeconds(1));
    }

    void record(HttpServletRequest request) {
        buffer.record(TrafficWorkload.from(request));
    }

    void collect() {
        long second = clock.instant().getEpochSecond();
        long reportThrough = minuteOf(second - REPORT_DELAY_SECONDS) - 1;
        TrafficObservationBuffer.Batch batch = buffer.drain(second);
        if (batch.dropped() > 0) {
            log.warn("API traffic observation buffer filled, dropped {} observations", batch.dropped());
        }
        Map<Long, long[]> completed = batch.counts();
        if (completed.isEmpty() && unreportedMinute > reportThrough) {
            return;
        }
        try {
            RedisCommands<String, String> commands = redisCommands();
            completed.forEach((time, counts) -> store(commands, time, counts));
            if (unreportedMinute <= reportThrough) {
                report(commands, reportThrough);
                unreportedMinute = reportThrough + 1;
            }
            if (redisUnavailable) {
                log.info("Redis API traffic observation resumed");
                redisUnavailable = false;
            }
        } catch (RedisException exception) {
            if (!redisUnavailable) {
                log.warn("Redis API traffic observation unavailable; observed traffic counts may be incomplete");
                redisUnavailable = true;
            }
        }
    }

    private RedisCommands<String, String> redisCommands() {
        if (connection == null) {
            connection = client.connect();
        }
        return connection.sync();
    }

    private void store(RedisCommands<String, String> commands, long second, long... counts) {
        long offset = Math.floorMod(second, MINUTE_SECONDS);
        String[] arguments = new String[2 + 2 * WORKLOADS.length];
        arguments[0] = "batch:" + instanceId + ":" + offset;
        arguments[1] = Long.toString(RETENTION_SECONDS);
        for (int index = 0; index < WORKLOADS.length; index++) {
            arguments[2 + index * 2] = WORKLOADS[index].redisField(offset);
            arguments[3 + index * 2] = Long.toString(counts[index]);
        }
        commands.eval(STORE_COUNTS, ScriptOutputType.INTEGER, new String[]{countsKey(minuteOf(second))}, arguments);
    }

    private static void report(RedisCommands<String, String> commands, long minute) {
        Map<String, String> current = commands.hgetall(countsKey(minute));
        if (current.isEmpty()) {
            return;
        }
        Map<String, String> previous = commands.hgetall(countsKey(minute - 1));
        String reportKey = KEY_PREFIX + "reported:" + minute;
        if (commands.set(reportKey, "1", SetArgs.Builder.nx().ex(RETENTION_SECONDS)) == null) {
            return;
        }
        for (TrafficWorkload workload : WORKLOADS) {
            TrafficPeaks peaks = TrafficPeaks.calculate(workload, previous, current);
            log.info("API traffic observation minute={} workload={} requests={} peak1s={} peak10s={} peak60s={}",
                Instant.ofEpochSecond(minute * MINUTE_SECONDS), workload, peaks.requests(),
                peaks.peakSecond(), peaks.peakTenSeconds(), peaks.peakMinute());
        }
    }

    private static long minuteOf(long second) {
        return Math.floorDiv(second, MINUTE_SECONDS);
    }

    static String countsKey(long minute) {
        return KEY_PREFIX + "counts:" + minute;
    }

    @Override
    public void close() {
        worker.destroy();
        if (connection != null) {
            connection.close();
        }
    }
}
