package uk.gov.hmcts.juror.api.config.ratelimit;

import java.util.Map;

record TrafficPeaks(long requests, long peakSecond, long peakTenSeconds, long peakMinute) {
    private static final int MINUTE_SECONDS = 60;

    static TrafficPeaks calculate(TrafficWorkload workload, Map<String, String> previous, Map<String, String> current) {
        long[] totals = new long[2 * MINUTE_SECONDS + 1];
        long peakSecond = 0;
        long peakTenSeconds = 0;
        long peakMinute = 0;
        for (int index = 0; index < 2 * MINUTE_SECONDS; index++) {
            boolean inCurrentMinute = index >= MINUTE_SECONDS;
            Map<String, String> minute = inCurrentMinute ? current : previous;
            long requests = Long.parseLong(minute.getOrDefault(workload.redisField(index % MINUTE_SECONDS), "0"));
            int end = index + 1;
            totals[end] = totals[index] + requests;
            if (inCurrentMinute) {
                peakSecond = Math.max(peakSecond, requests);
                peakTenSeconds = Math.max(peakTenSeconds, totals[end] - totals[end - 10]);
                peakMinute = Math.max(peakMinute, totals[end] - totals[end - MINUTE_SECONDS]);
            }
        }
        return new TrafficPeaks(totals[2 * MINUTE_SECONDS] - totals[MINUTE_SECONDS],
            peakSecond, peakTenSeconds, peakMinute);
    }
}
