package org.traccar.api.resource.tracker;

import org.traccar.api.resource.tracker.TrackerGpsService.RateLimitDecision;
import org.traccar.api.resource.tracker.TrackerGpsService.TrackerGpsResult;

import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import java.util.LinkedHashMap;
import java.util.Map;

public final class TrackerHttpSupport {

    private TrackerHttpSupport() {
    }

    public static Response buildResponse(
            TrackerGpsResult result, RateLimitDecision rateDecision, TrackerGpsService service) {
        return buildResponse(result.getHttpStatus(), result.getBody(), rateDecision, service);
    }

    public static Response buildResponse(
            int httpStatus, Object body, RateLimitDecision rateDecision, TrackerGpsService service) {
        Map<String, String> headers = buildSecurityHeaders();
        if (rateDecision != null) {
            headers.putAll(service.buildRateLimitHeaders(rateDecision));
        }
        Response.ResponseBuilder builder = Response.status(httpStatus).entity(body);
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            builder.header(entry.getKey(), entry.getValue());
        }
        return builder.build();
    }

    private static Map<String, String> buildSecurityHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Access-Control-Allow-Origin", "*");
        headers.put(HttpHeaders.CACHE_CONTROL, "no-store, no-cache, must-revalidate");
        headers.put("Connection", "keep-alive");
        headers.put("Content-Security-Policy",
                "default-src 'self';base-uri 'self';font-src 'self' https: data:;"
                        + "form-action 'self';frame-ancestors 'self';img-src 'self' data:;"
                        + "object-src 'none';script-src 'self';script-src-attr 'none';"
                        + "style-src 'self' https: 'unsafe-inline';upgrade-insecure-requests");
        headers.put(HttpHeaders.CONTENT_TYPE, "application/json; charset=UTF-8");
        headers.put("Cross-Origin-Opener-Policy", "same-origin");
        headers.put("Cross-Origin-Resource-Policy", "same-origin");
        headers.put(HttpHeaders.EXPIRES, "Thu, 19 Nov 1981 08:52:00 GMT");
        headers.put("Keep-Alive", "timeout=5");
        headers.put("Origin-Agent-Cluster", "?1");
        headers.put("Pragma", "no-cache");
        headers.put("Referrer-Policy", "no-referrer");
        headers.put("Strict-Transport-Security", "max-age=15552000; includeSubDomains");
        headers.put("X-Content-Type-Options", "nosniff");
        headers.put("X-Dns-Prefetch-Control", "off");
        headers.put("X-Download-Options", "noop");
        headers.put("X-Frame-Options", "SAMEORIGIN");
        headers.put("X-Permitted-Cross-Domain-Policies", "none");
        headers.put("X-Xss-Protection", "0");
        return headers;
    }
}
