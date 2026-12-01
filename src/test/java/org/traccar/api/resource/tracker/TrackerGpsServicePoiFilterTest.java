package org.traccar.api.resource.tracker;

import org.junit.jupiter.api.Test;
import org.traccar.api.resource.tracker.TrackerGpsService.TrackerGpsResult;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class TrackerGpsServicePoiFilterTest {

    private static final String AUTH = "Bearer test-token";
    private static final String IMEI = "860350042979672";
    private static final String START = "2026-06-01 00:00:00";
    private static final String END = "2026-06-01 23:59:59";

    private TrackerGpsService newService(TraccarApiClient client) {
        return new TrackerGpsService(client);
    }

    private TraccarDeviceDto device(long id) {
        TraccarDeviceDto d = new TraccarDeviceDto();
        d.setId(id);
        return d;
    }

    private TraccarPositionDto pos(double lat, double lon) {
        TraccarPositionDto p = new TraccarPositionDto();
        p.setLatitude(lat);
        p.setLongitude(lon);
        return p;
    }

    // 3 points from (0,0): 0 m, ~111 m (0.001 deg lat), ~2226 m (0.02 deg lat)
    private TraccarApiClient clientWithThreePoints() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH))).thenReturn(List.of(device(7)));
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH)))
                .thenReturn(List.of(pos(0.0, 0.0), pos(0.001, 0.0), pos(0.02, 0.0)));
        return client;
    }

    private int dataSize(TrackerGpsResult r) {
        return r.getBody().getData().size();
    }

    @Test
    void keepsInsideDropsOutsideAtDefaultRadius() throws Exception {
        TrackerGpsService svc = newService(clientWithThreePoints());
        // center (0,0), radius omitted -> default 500 m: keeps 0 m and 111 m, drops 2226 m
        TrackerGpsResult r = svc.fetch(AUTH, IMEI, START, END, false,"0.0", "0.0", null, "1.2.3.4");
        assertEquals(200, r.getHttpStatus());
        assertEquals(2, dataSize(r));
    }

    @Test
    void explicitRadiusKeepsFartherPoint() throws Exception {
        TrackerGpsService svc = newService(clientWithThreePoints());
        // radius 3000 m keeps all three (farthest is ~2226 m)
        TrackerGpsResult r = svc.fetch(AUTH, IMEI, START, END, false,"0.0", "0.0", "3000", "1.2.3.4");
        assertEquals(200, r.getHttpStatus());
        assertEquals(3, dataSize(r));
    }

    @Test
    void noPoiParamsReturnsAll() throws Exception {
        TrackerGpsService svc = newService(clientWithThreePoints());
        TrackerGpsResult r = svc.fetch(AUTH, IMEI, START, END, false,null, null, null, "1.2.3.4");
        assertEquals(200, r.getHttpStatus());
        assertEquals(3, dataSize(r));
    }

    @Test
    void radiusWithoutCenterReturns400() throws Exception {
        TrackerGpsService svc = newService(clientWithThreePoints());
        TrackerGpsResult r = svc.fetch(AUTH, IMEI, START, END, false, null, null, "100", "1.2.3.4");
        assertEquals(400, r.getHttpStatus());
    }

    @Test
    void nanCoordinateReturns400() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH)))
                .thenReturn(List.of(device(7)));
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH)))
                .thenReturn(List.of(pos(0.0, 0.0)));
        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, START, END, false, "NaN", "0.0", null, "1.2.3.4");
        assertEquals(400, r.getHttpStatus());
    }

    @Test
    void infiniteRadiusReturns400() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq(IMEI), eq(AUTH)))
                .thenReturn(List.of(device(7)));
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH)))
                .thenReturn(List.of(pos(0.0, 0.0)));
        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, START, END, false, "0.0", "0.0", "Infinity", "1.2.3.4");
        assertEquals(400, r.getHttpStatus());
    }

    @Test
    void onlyOneCoordReturns400AndDoesNotCallTraccar() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, START, END, false,"0.0", null, null, "1.2.3.4");
        assertEquals(400, r.getHttpStatus());
        verify(client, never()).findDevicesByUniqueId(any(), any());
        verify(client, never()).findPositions(anyLong(), any(), any(), any());
    }

    @Test
    void nonNumericCoordReturns400() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, START, END, false,"abc", "0.0", null, "1.2.3.4");
        assertEquals(400, r.getHttpStatus());
    }

    @Test
    void outOfRangeCoordReturns400() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, START, END, false,"91", "0.0", null, "1.2.3.4");
        assertEquals(400, r.getHttpStatus());
    }

    @Test
    void nonPositiveRadiusReturns400() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        TrackerGpsResult r = newService(client).fetch(AUTH, IMEI, START, END, false,"0.0", "0.0", "0", "1.2.3.4");
        assertEquals(400, r.getHttpStatus());
    }
}
