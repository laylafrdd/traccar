package org.traccar.api.resource.tracker;

import org.junit.jupiter.api.Test;
import org.traccar.api.resource.tracker.TrackerGpsService.TrackerGpsResult;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class TrackerGpsServiceRealtimeTest {

    private static final String AUTH = "Bearer test-token";
    private static final String IMEI = "860350042970001";

    private TrackerGpsService newService(TraccarApiClient client) {
        return new TrackerGpsService(client);
    }

    private TraccarDeviceDto device(long id, String name) {
        TraccarDeviceDto d = new TraccarDeviceDto();
        d.setId(id);
        d.setName(name);
        return d;
    }

    private TraccarPositionDto pos(double lat, double lon) {
        TraccarPositionDto p = new TraccarPositionDto();
        p.setLatitude(lat);
        p.setLongitude(lon);
        return p;
    }

    @Test
    void realtimeFetchesLatestWithNullDates() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(pos(-7.0, 110.0)));

        TrackerGpsResult r = newService(client).fetch(
                AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        verify(client).findPositions(eq(1L), isNull(), isNull(), eq(AUTH));
    }

    @Test
    void realtimeIgnoresMalformedDates() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(pos(-7.0, 110.0)));

        TrackerGpsResult r = newService(client).fetch(
                AUTH, IMEI, "not-a-date", "garbage", true, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
    }

    @Test
    void rangeModeMissingDatesReturns400() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);

        TrackerGpsResult r = newService(client).fetch(
                AUTH, IMEI, null, null, false, null, null, null, "1.2.3.4");

        assertEquals(400, r.getHttpStatus());
        verify(client, never()).findDevicesByUniqueId(any(), any());
        verify(client, never()).findPositions(anyLong(), any(), any(), any());
    }

    @Test
    void rangeModeWithDatesQueriesRange() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), any(), any(), eq(AUTH)))
                .thenReturn(List.of(pos(-7.0, 110.0), pos(-7.1, 110.1)));

        TrackerGpsResult r = newService(client).fetch(
                AUTH, IMEI, "2026-06-01 00:00:00", "2026-06-01 23:59:59", false, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(2, r.getBody().getData().size());
    }
}
