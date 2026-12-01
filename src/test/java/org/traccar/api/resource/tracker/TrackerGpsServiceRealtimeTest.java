package org.traccar.api.resource.tracker;

import org.junit.jupiter.api.Test;
import org.traccar.api.resource.tracker.TrackerGpsService.TrackerGpsResult;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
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

    private TraccarPositionDto posWithTime(long id, double lat, double lon, String fixTime) {
        TraccarPositionDto p = pos(lat, lon);
        p.setId(id);
        p.setFixTime(fixTime);
        return p;
    }

    @Test
    void multipleUpstreamPositionsReturnSingleLatest() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of(
                posWithTime(10, -7.0, 110.0, "2026-06-01T01:00:00Z"),
                posWithTime(11, -7.1, 110.1, "2026-06-01T03:00:00Z"),
                posWithTime(12, -7.2, 110.2, "2026-06-01T02:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        assertEquals("-7.100000", r.getBody().getData().get(0).getLatitude());
    }

    @Test
    void staleLatestStillReturned() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(posWithTime(10, -7.0, 110.0, "2020-01-01T00:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        assertEquals("2020-01-01 07:00:00+07:00", r.getBody().getData().get(0).getTime());
    }

    @Test
    void nullFixTimeSkippedWhenAlternativeExists() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of(
                posWithTime(10, -7.0, 110.0, null),
                posWithTime(11, -7.1, 110.1, "2026-06-01T03:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        assertEquals("-7.100000", r.getBody().getData().get(0).getLatitude());
    }

    @Test
    void allNullFixTimePicksFirstUpstreamElement() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of(
                posWithTime(10, -7.0, 110.0, null),
                posWithTime(11, -7.1, 110.1, null)));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals("-7.000000", r.getBody().getData().get(0).getLatitude());
    }

    @Test
    void allNullFixTimePicksFirstUpstreamElementRegardlessOfId() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of(
                posWithTime(11, -7.1, 110.1, null),
                posWithTime(10, -7.0, 110.0, null)));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        assertEquals("-7.100000", r.getBody().getData().get(0).getLatitude());
    }

    @Test
    void equalFixTimeHigherIdWins() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of(
                posWithTime(100, -7.0, 110.0, "2026-06-01T03:00:00Z"),
                posWithTime(200, -7.1, 110.1, "2026-06-01T03:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        assertEquals("-7.100000", r.getBody().getData().get(0).getLatitude());
    }

    @Test
    void realtimeSingleDeviceWithoutPositionReturns404() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of());

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        assertEquals(404, r.getHttpStatus());
    }

    @Test
    void requiredAttributesPresentOnRealtimePosition() throws Exception {
        TraccarPositionDto p = posWithTime(10, -7.0, 110.0, "2026-06-01T03:00:00Z");
        p.setValid(true);
        p.setAttributes(java.util.Map.of("batteryLevel", 80, "motion", false));
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(1, "Truk 1")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of(p));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        TrackerGpsAttributes a = r.getBody().getData().get(0).getAttributes();
        assertEquals("Truk 1", a.getDeviceName());
        assertTrue(a.isGpsValid());
        assertEquals(Integer.valueOf(80), a.getTrackerBattery());
        assertTrue(a.isParking());
    }
}
