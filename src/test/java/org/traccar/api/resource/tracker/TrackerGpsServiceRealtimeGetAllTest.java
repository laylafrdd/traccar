package org.traccar.api.resource.tracker;

import org.junit.jupiter.api.Test;
import org.traccar.api.resource.tracker.TrackerGpsService.TrackerGpsResult;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class TrackerGpsServiceRealtimeGetAllTest {

    private static final String AUTH = "Bearer test-token";

    private TrackerGpsService newService(TraccarApiClient client) {
        return new TrackerGpsService(client);
    }

    private TraccarDeviceDto device(long id, String uniqueId) {
        TraccarDeviceDto d = new TraccarDeviceDto();
        d.setId(id);
        d.setUniqueId(uniqueId);
        return d;
    }

    private TraccarPositionDto pos(double lat, double lon) {
        TraccarPositionDto p = new TraccarPositionDto();
        p.setLatitude(lat);
        p.setLongitude(lon);
        return p;
    }

    @Test
    void getRealtimeAllReturnsOnePerDeviceSkippingEmpty() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq("IMEI-A"), eq(AUTH))).thenReturn(List.of(device(1, "IMEI-A")));
        when(client.findDevicesByUniqueId(eq("IMEI-B"), eq(AUTH))).thenReturn(List.of(device(2, "IMEI-B")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(pos(-7.0, 110.0)));
        when(client.findPositions(eq(2L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of());

        TrackerGpsResult r = newService(client).fetch(AUTH, "IMEI-A,IMEI-B", null, null, true, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        assertEquals("IMEI-A", r.getBody().getData().get(0).getGpsId());
    }

    @Test
    void getRealtimeAllMissingDeviceMixedWithValidReturnsPartial() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq("IMEI-A"), eq(AUTH))).thenReturn(List.of(device(1, "IMEI-A")));
        when(client.findDevicesByUniqueId(eq("IMEI-MISSING"), eq(AUTH))).thenReturn(List.of());
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(pos(-7.0, 110.0)));

        TrackerGpsResult r = newService(client).fetch(AUTH, "IMEI-A,IMEI-MISSING", null, null, true, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
        assertEquals("IMEI-A", r.getBody().getData().get(0).getGpsId());
    }

    @Test
    void getRealtimeAllAllWithoutPositionsReturns404() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq("IMEI-A"), eq(AUTH))).thenReturn(List.of(device(1, "IMEI-A")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of());

        TrackerGpsResult r = newService(client).fetch(AUTH, "IMEI-A", null, null, true, null, null, null, "1.2.3.4");

        assertEquals(404, r.getHttpStatus());
    }

    @Test
    void getRealtimeAllAllMissingDevicesReturns404() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq("IMEI-MISSING"), eq(AUTH))).thenReturn(List.of());

        TrackerGpsResult r = newService(client).fetch(AUTH, "IMEI-MISSING", null, null, true, null, null, null, "1.2.3.4");

        assertEquals(404, r.getHttpStatus());
    }

    @Test
    void realtimeRangeModeStillValidatesDates() {
        TraccarApiClient client = mock(TraccarApiClient.class);
        TrackerGpsResult r = newService(client).fetch(AUTH, "IMEI-A", null, null, false, null, null, null, "1.2.3.4");
        assertEquals(400, r.getHttpStatus());
    }

    @Test
    void duplicateImeisReturnOnePositionPerDevice() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq("IMEI-A"), eq(AUTH))).thenReturn(List.of(device(1, "IMEI-A")));
        when(client.findPositions(eq(1L), isNull(), isNull(), eq(AUTH)))
                .thenReturn(List.of(pos(-7.0, 110.0)));

        TrackerGpsResult r = newService(client)
                .fetch(AUTH, "IMEI-A,IMEI-A", null, null, true, null, null, null, "1.2.3.4");

        assertEquals(200, r.getHttpStatus());
        assertEquals(1, r.getBody().getData().size());
    }

    @Test
    void getRealtimeAllMissingAndPositionlessCombinedMessage() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(eq("IMEI-MISSING"), eq(AUTH))).thenReturn(List.of());
        when(client.findDevicesByUniqueId(eq("IMEI-NOPOS"), eq(AUTH))).thenReturn(List.of(device(2, "IMEI-NOPOS")));
        when(client.findPositions(eq(2L), isNull(), isNull(), eq(AUTH))).thenReturn(List.of());

        TrackerGpsResult r = newService(client)
                .fetch(AUTH, "IMEI-MISSING,IMEI-NOPOS", null, null, true, null, null, null, "1.2.3.4");

        assertEquals(404, r.getHttpStatus());
        assertEquals(true, r.getBody().getMessage().contains("IMEI-MISSING"));
        assertEquals(true, r.getBody().getMessage().contains("IMEI-NOPOS"));
    }
}
