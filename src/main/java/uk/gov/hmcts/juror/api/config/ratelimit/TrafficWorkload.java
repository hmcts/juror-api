package uk.gov.hmcts.juror.api.config.ratelimit;

import jakarta.servlet.http.HttpServletRequest;

enum TrafficWorkload {
    TOTAL,
    PNC,
    COMMS,
    OTHER;

    static TrafficWorkload from(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if ("PATCH".equals(request.getMethod()) && path.startsWith("/api/v1/moj/juror-record/pnc/")) {
            return PNC;
        }
        if ("GET".equals(request.getMethod())
            && ("/api/v1/bureau/cron".equals(path) || "/api/v1/bureau/cron/".equals(path))) {
            return COMMS;
        }
        return OTHER;
    }

    String redisField(long secondOfMinute) {
        return secondOfMinute + ":" + name();
    }
}
