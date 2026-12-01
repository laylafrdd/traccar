package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.traccar.api.resource.tracker.TrackerGpsService.TrackerGpsResult;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class TrackerGpsServiceRealtimePoiTest {

    private static final String AUTH = "Bearer test-token";
    private static final String IMEI = "860350042979672";

    private TrackerGpsService newService(TraccarApiClient client) {
        return new TrackerGpsService(client);
    }

    private TraccarDeviceDto device(long id) {
        TraccarDeviceDto d = new TraccarDeviceDto();
        d.setId(id);
        return d;
    }

    private TraccarPositionDto posWithTime(long id, double lat, double lon, String fixTime) {
        TraccarPositionDto p = new TraccarPositionDto();
        p.setId(id);
        p.setLatitude(lat);
        p.setLongitude(lon);
        p.setFixTime(fixTime);
        return p;
    }

    @Test
    void realtimePoiInsideAnnotatesLatestPosition() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(7)));
        when(client.findPositions(eq(7L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(posWithTime(1, 0.0, 0.0, "2026-06-01T03:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, "0.0", "0.0", null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        TrackerGpsPosition position = r.getBody().getData().get(0);
        assertEquals(Integer.valueOf(0), position.getAttributes().getPoiDistance());
        assertEquals(Boolean.TRUE, position.getAttributes().getPoiInside());
    }

    @Test
    void realtimePoiOutsideStillReturnsLatestWithInsideFalse() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(7)));
        when(client.findPositions(eq(7L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(posWithTime(1, 0.0, 0.0, "2026-06-01T03:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, "1.0", "0.0", null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        TrackerGpsPosition position = r.getBody().getData().get(0);
        assertEquals(Integer.valueOf(111195), position.getAttributes().getPoiDistance());
        assertEquals(Boolean.FALSE, position.getAttributes().getPoiInside());
    }

    @Test
    void realtimePoiBoundaryRoundingUsesRawDistance() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(7)));
        when(client.findPositions(eq(7L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(posWithTime(1, 0.0045, 0.0, "2026-06-01T03:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, "0.0", "0.0", "500", "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        TrackerGpsPosition position = r.getBody().getData().get(0);
        assertEquals(Integer.valueOf(500), position.getAttributes().getPoiDistance());
        assertEquals(Boolean.FALSE, position.getAttributes().getPoiInside());
    }

    @Test
    void realtimeWithoutPoiLeavesPoiFieldsAbsentInJson() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(7)));
        when(client.findPositions(eq(7L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(posWithTime(1, 0.0, 0.0, "2026-06-01T03:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, null, null, null, "1.2.3.4");

        String json = new ObjectMapper().writeValueAsString(r.getBody());
        assertTrue(json.indexOf("poi_distance") < 0, json);
        assertTrue(json.indexOf("poi_inside") < 0, json);
    }

    @Test
    void realtimeInvalidPoiStillReturns400() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, "0.0", "0.0", "0", "1.2.3.4");
        assertEquals(400, r.getHttpStatus());
    }

    @Test
    void realtimePoiDoesNotFilterOlderPositionsSelection() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(7)));
        when(client.findPositions(eq(7L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of(
                posWithTime(1, 0.0, 0.0, "2026-06-01T01:00:00Z"),
                posWithTime(2, 1.0, 0.0, "2026-06-01T03:00:00Z")));

        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, null, null, true, "0.0", "0.0", "500", "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        assertEquals("1.000000", r.getBody().getData().get(0).getLatitude());
        assertEquals(Boolean.FALSE, r.getBody().getData().get(0).getAttributes().getPoiInside());
    }
}
