package org.traccar.api.resource.tracker;

import org.junit.jupiter.api.Test;
import org.traccar.api.resource.tracker.TraccarApiClient.TraccarApiException;
import org.traccar.api.resource.tracker.TrackerGpsService.TrackerResult;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class TrackerGpsServiceHistoryTest {

    private static final String IMEI = "860350042979672";
    private static final String AUTH = "Bearer test-token";

    private TrackerGpsService newService(TraccarApiClient client) {
        return new TrackerGpsService(client);
    }

    private TraccarDeviceDto device(long id) {
        TraccarDeviceDto d = new TraccarDeviceDto();
        d.setId(id);
        d.setUniqueId(IMEI);
        return d;
    }

    private TraccarPositionDto pos(double lon, double lat) {
        TraccarPositionDto p = new TraccarPositionDto();
        p.setLongitude(lon);
        p.setLatitude(lat);
        return p;
    }

    @Test
    void fetchHistoryBuildsRoute() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of(device(7L)));
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH))).thenReturn(List.of(
                pos(110.771138, -7.027128),
                pos(110.769000, -7.024000),
                pos(110.766691, -7.020135)));

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4");

        assertEquals(200, result.getHttpStatus());
        TrackerHistoryResponse body = (TrackerHistoryResponse) result.getBody();
        assertEquals(3, body.getData().getPath().getCoordinates().size());
        assertEquals(new BigDecimal("110.771138"), body.getData().getPath().getCoordinates().get(0)[0]);
        assertEquals(new BigDecimal("-7.027128"), body.getData().getStartPoint().getCoordinates()[1]);
        assertEquals(new BigDecimal("110.766691"), body.getData().getEndPoint().getCoordinates()[0]);
    }

    @Test
    void fetchHistoryDeviceNotFoundReturns404() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of());

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4");

        assertEquals(404, result.getHttpStatus());
    }

    @Test
    void fetchHistoryBlankDatesDefaultToTodayAndFetch() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of(device(7L)));
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH))).thenReturn(List.of());

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "", "", "1.2.3.4");

        assertEquals(200, result.getHttpStatus());
        TrackerHistoryResponse body = (TrackerHistoryResponse) result.getBody();
        assertEquals(0, body.getData().getPath().getCoordinates().size());
        verify(client).findPositions(eq(7L), any(), any(), eq(AUTH));
    }

    @Test
    void fetchHistoryStartAfterEndReturns400() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-02", "2026-06-01", "1.2.3.4");

        assertEquals(400, result.getHttpStatus());
        verify(client, never()).findDevicesByUniqueId(any(), any());
    }

    @Test
    void fetchHistoryRangeTooWideReturns400() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-15", "1.2.3.4");

        assertEquals(400, result.getHttpStatus());
        verify(client, never()).findDevicesByUniqueId(any(), any());
    }

    @Test
    void fetchHistoryPropagatesTraccarError() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenThrow(new TraccarApiException("down", 502));

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4");

        assertEquals(502, result.getHttpStatus());
    }

    @Test
    void fetchHistoryMissingAuthReturns401() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);

        TrackerResult result = newService(client).fetchHistory("", IMEI, "2026-06-01", "2026-06-02", "1.2.3.4");

        assertEquals(401, result.getHttpStatus());
        verify(client, never()).findDevicesByUniqueId(any(), any());
    }
}
