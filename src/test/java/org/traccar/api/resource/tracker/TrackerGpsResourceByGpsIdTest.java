package org.traccar.api.resource.tracker;

import org.junit.jupiter.api.Test;
import org.traccar.api.resource.tracker.TrackerGpsService.TrackerGpsResult;

import jakarta.ws.rs.core.Response;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class TrackerGpsResourceByGpsIdTest {

    private static final String IMEI = "860350042979672";
    private static final String AUTH = "Bearer test-token";

    @Test
    void getByGpsIdWithoutRealtimeDelegatesAsRangeMode() {
        TrackerGpsService service = mock(TrackerGpsService.class);
        TrackerGpsResult ok = TrackerGpsResult.ok(
                List.of(), TrackerGpsService.RateLimitDecision.allowed(9, 0L));
        when(service.fetch(eq(AUTH), eq(IMEI), eq("2026-06-01"), eq("2026-06-02"),
                eq(false), any(), any(), any(), any())).thenReturn(ok);

        TrackerGpsResource resource = new TrackerGpsResource(service);

        Response response = resource.getByGpsId(IMEI, "2026-06-01", "2026-06-02", null,
                null, null, null, AUTH, null, null);

        assertEquals(200, response.getStatus());
        verify(service).fetch(eq(AUTH), eq(IMEI), eq("2026-06-01"), eq("2026-06-02"),
                eq(false), isNull(), isNull(), isNull(), eq("anonymous"));
    }

    @Test
    void getByGpsIdRealtimeDelegatesToFetch() {
        TrackerGpsService service = mock(TrackerGpsService.class);
        TrackerGpsResult ok = TrackerGpsResult.ok(
                List.of(), TrackerGpsService.RateLimitDecision.allowed(9, 0L));
        when(service.fetch(eq(AUTH), eq(IMEI), any(), any(),
                eq(true), any(), any(), any(), any())).thenReturn(ok);

        TrackerGpsResource resource = new TrackerGpsResource(service);

        Response response = resource.getByGpsId(IMEI, null, null, "true",
                null, null, null, AUTH, null, null);

        assertEquals(200, response.getStatus());
        verify(service).fetch(eq(AUTH), eq(IMEI), isNull(), isNull(),
                eq(true), isNull(), isNull(), isNull(), eq("anonymous"));
    }

    @Test
    void getByGpsIdForwardsPoiParams() {
        TrackerGpsService service = mock(TrackerGpsService.class);
        TrackerGpsResult ok = TrackerGpsResult.ok(
                List.of(), TrackerGpsService.RateLimitDecision.allowed(9, 0L));
        when(service.fetch(eq(AUTH), eq(IMEI), isNull(), isNull(),
                eq(true), eq("-7.0"), eq("110.0"), eq("300"), any())).thenReturn(ok);

        TrackerGpsResource resource = new TrackerGpsResource(service);

        Response response = resource.getByGpsId(IMEI, null, null, "true",
                "-7.0", "110.0", "300", AUTH, null, null);

        assertEquals(200, response.getStatus());
        verify(service).fetch(eq(AUTH), eq(IMEI), isNull(), isNull(),
                eq(true), eq("-7.0"), eq("110.0"), eq("300"), eq("anonymous"));
    }
}
