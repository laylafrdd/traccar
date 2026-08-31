package org.traccar.api.resource.tracker;

import org.junit.jupiter.api.Test;
import org.traccar.api.resource.tracker.TrackerGpsService.TrackerGpsResult;

import jakarta.ws.rs.core.Response;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class TrackerGpsResourcePoiParamTest {

    private static final String AUTH = "Bearer test-token";

    @Test
    void getForwardsPoiParamsToFetch() {
        TrackerGpsService service = mock(TrackerGpsService.class);
        TrackerGpsResult ok = TrackerGpsResult.ok(
                List.of(), TrackerGpsService.RateLimitDecision.allowed(9, 0L));
        when(service.fetch(eq(AUTH), eq("111"), eq("2026-06-01"), eq("2026-06-02"),
                eq(true), eq("1.5"), eq("2.5"), eq("750"), any())).thenReturn(ok);

        TrackerGpsResource resource = new TrackerGpsResource(service);

        // get(gpsIds, startDt, endDt, isRealtime, poiLat, poiLong, poiRadius, stats, auth, fwd, realIp)
        Response response = resource.get(
                "111", "2026-06-01", "2026-06-02", "true",
                "1.5", "2.5", "750", null, AUTH, null, null);

        assertEquals(200, response.getStatus());
        verify(service).fetch(eq(AUTH), eq("111"), eq("2026-06-01"), eq("2026-06-02"),
                eq(true), eq("1.5"), eq("2.5"), eq("750"), eq("anonymous"));
    }
}
