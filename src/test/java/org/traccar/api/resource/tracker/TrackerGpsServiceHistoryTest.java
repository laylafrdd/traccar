package org.traccar.api.resource.tracker;

import org.junit.jupiter.api.Test;
import org.traccar.api.resource.tracker.TraccarApiClient.TraccarApiException;
import org.traccar.api.resource.tracker.TrackerGpsService.TrackerResult;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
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

    private TraccarDeviceDto namedDevice(long id) {
        TraccarDeviceDto d = device(id);
        d.setName("Armada 7");
        return d;
    }

    private TraccarPositionDto posWithMeta(
            double lon, double lat, String fixTime, boolean valid, java.util.Map<String, Object> attrs) {
        TraccarPositionDto p = pos(lon, lat);
        p.setFixTime(fixTime);
        p.setValid(valid);
        p.setAttributes(attrs);
        return p;
    }

    @Test
    void fetchHistoryBuildsPointsMatchingPath() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of(namedDevice(7L)));
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH))).thenReturn(List.of(
                posWithMeta(110.771138, -7.027128, "2026-06-01T01:00:00Z", true, java.util.Map.of("batteryLevel", 80)),
                posWithMeta(110.769000, -7.024000, "2026-06-01T02:00:00Z", true, java.util.Map.of()),
                posWithMeta(110.766691, -7.020135, "2026-06-01T03:00:00Z", false, java.util.Map.of("motion", true))));

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4", null, null, null);

        assertEquals(200, result.getHttpStatus());
        TrackerHistory history = ((TrackerHistoryResponse) result.getBody()).getData();
        assertEquals(3, history.getPoints().size());
        assertEquals(3, history.getPath().getCoordinates().size());
        TrackerHistoryPoint first = history.getPoints().get(0);
        assertEquals("2026-06-01 08:00:00+07:00", first.getTime());
        assertEquals("-7.027128", first.getLatitude());
        assertEquals("110.771138", first.getLongitude());
        assertEquals("Armada 7", first.getAttributes().getDeviceName());
        assertEquals(Integer.valueOf(80), first.getAttributes().getTrackerBattery());
        assertTrue(first.getAttributes().isGpsValid());
        TrackerHistoryPoint last = history.getPoints().get(2);
        assertFalse(last.getAttributes().isParking());
    }

    @Test
    void fetchHistoryLargePositionCountIsHandled() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of(device(7L)));
        List<TraccarPositionDto> positions = new java.util.ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            positions.add(posWithMeta(110.0 + i * 0.00001, -7.0 + i * 0.00001,
                    String.format("2026-06-01T%02d:%02d:00Z", i / 60 % 24, i % 60), true, java.util.Map.of()));
        }
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH))).thenReturn(positions);

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-08", "1.2.3.4", null, null, null);

        assertEquals(200, result.getHttpStatus());
        TrackerHistory history = ((TrackerHistoryResponse) result.getBody()).getData();
        assertEquals(5000, history.getPoints().size());
        assertEquals(5000, history.getPath().getCoordinates().size());
    }

    @Test
    void fetchHistoryNullFixTimeRowDoesNotThrowAndSortsFirst() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of(device(7L)));
        List<TraccarPositionDto> positions = new java.util.ArrayList<>();
        for (int i = 1; i <= 33; i++) {
            String fixTime = i == 12 ? null
                    : String.format("2026-06-01T%02d:%02d:00Z", i / 60, i % 60);
            TraccarPositionDto p = posWithMeta(
                    110.0 + i * 0.0001, -7.0 + i * 0.0001, fixTime, true, java.util.Map.of());
            p.setId(i);
            positions.add(p);
        }
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH))).thenReturn(positions);

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4", null, null, null);

        assertEquals(200, result.getHttpStatus());
        TrackerHistory history = ((TrackerHistoryResponse) result.getBody()).getData();
        assertEquals(33, history.getPoints().size());
        assertEquals("110.001200", history.getPoints().get(0).getLongitude());
        assertEquals(new BigDecimal("110.003300"), history.getEndPoint().getCoordinates()[0]);
    }

    @Test
    void fetchHistoryMalformedFixTimeRowDoesNotThrow() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of(device(7L)));
        List<TraccarPositionDto> positions = new java.util.ArrayList<>();
        for (int i = 1; i <= 40; i++) {
            String fixTime = i == 20 ? "not-a-date"
                    : String.format("2026-06-01T%02d:%02d:00Z", i / 60, i % 60);
            TraccarPositionDto p = posWithMeta(
                    110.0 + i * 0.0001, -7.0 + i * 0.0001, fixTime, true, java.util.Map.of());
            p.setId(i);
            positions.add(p);
        }
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH))).thenReturn(positions);

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4", null, null, null);

        assertEquals(200, result.getHttpStatus());
        TrackerHistory history = ((TrackerHistoryResponse) result.getBody()).getData();
        assertEquals(40, history.getPoints().size());
        assertEquals("110.002000", history.getPoints().get(0).getLongitude());
    }

    @Test
    void fetchHistoryFiltersByPoiRadius() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of(device(7L)));
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH))).thenReturn(List.of(
                posWithMeta(0.0, 0.0, "2026-06-01T01:00:00Z", true, java.util.Map.of()),
                posWithMeta(0.0, 0.02, "2026-06-01T02:00:00Z", true, java.util.Map.of())));

        TrackerResult result = newService(client)
                .fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4", "0.0", "0.0", "500");

        assertEquals(200, result.getHttpStatus());
        TrackerHistory history = ((TrackerHistoryResponse) result.getBody()).getData();
        assertEquals(1, history.getPoints().size());
        assertEquals(1, history.getPath().getCoordinates().size());
    }

    @Test
    void fetchHistoryInvalidPoiReturns400() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);

        TrackerResult result = newService(client)
                .fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4", null, null, "100");

        assertEquals(400, result.getHttpStatus());
    }

    @Test
    void fetchHistoryEmptyPositionsYieldsEmptyPoints() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of(device(7L)));
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH))).thenReturn(List.of());

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4", null, null, null);

        TrackerHistory history = ((TrackerHistoryResponse) result.getBody()).getData();
        assertEquals(0, history.getPoints().size());
    }

    @Test
    void fetchHistoryOutOfOrderUpstreamStillChronological() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of(device(7L)));
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH))).thenReturn(List.of(
                posWithMeta(110.766691, -7.020135, "2026-06-01T03:00:00Z", true, java.util.Map.of()),
                posWithMeta(110.771138, -7.027128, "2026-06-01T01:00:00Z", true, java.util.Map.of()),
                posWithMeta(110.769000, -7.024000, "2026-06-01T02:00:00Z", true, java.util.Map.of())));

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4", null, null, null);

        assertEquals(200, result.getHttpStatus());
        TrackerHistory history = ((TrackerHistoryResponse) result.getBody()).getData();
        assertEquals("2026-06-01 08:00:00+07:00", history.getPoints().get(0).getTime());
        assertEquals("2026-06-01 10:00:00+07:00", history.getPoints().get(2).getTime());
        assertEquals(new BigDecimal("-7.027128"), history.getPath().getCoordinates().get(0)[1]);
        assertEquals(new BigDecimal("-7.020135"), history.getPath().getCoordinates().get(2)[1]);
        assertEquals(new BigDecimal("-7.027128"), history.getStartPoint().getCoordinates()[1]);
        assertEquals(new BigDecimal("-7.020135"), history.getEndPoint().getCoordinates()[1]);
        assertEquals("-7.027128", history.getPoints().get(0).getLatitude());
        assertEquals("-7.020135", history.getPoints().get(2).getLatitude());
    }

    @Test
    void fetchHistoryBuildsRoute() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of(device(7L)));
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH))).thenReturn(List.of(
                pos(110.771138, -7.027128),
                pos(110.769000, -7.024000),
                pos(110.766691, -7.020135)));

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4", null, null, null);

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

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4", null, null, null);

        assertEquals(404, result.getHttpStatus());
    }

    @Test
    void fetchHistoryBlankDatesDefaultToTodayAndFetch() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenReturn(List.of(device(7L)));
        when(client.findPositions(eq(7L), any(), any(), eq(AUTH))).thenReturn(List.of());

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "", "", "1.2.3.4", null, null, null);

        assertEquals(200, result.getHttpStatus());
        TrackerHistoryResponse body = (TrackerHistoryResponse) result.getBody();
        assertEquals(0, body.getData().getPath().getCoordinates().size());
        verify(client).findPositions(eq(7L), any(), any(), eq(AUTH));
    }

    @Test
    void fetchHistoryStartAfterEndReturns400() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-02", "2026-06-01", "1.2.3.4", null, null, null);

        assertEquals(400, result.getHttpStatus());
        verify(client, never()).findDevicesByUniqueId(any(), any());
    }

    @Test
    void fetchHistoryRangeTooWideReturns400() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-15", "1.2.3.4", null, null, null);

        assertEquals(400, result.getHttpStatus());
        verify(client, never()).findDevicesByUniqueId(any(), any());
    }

    @Test
    void fetchHistoryPropagatesTraccarError() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findDevicesByUniqueId(IMEI, AUTH)).thenThrow(new TraccarApiException("down", 502));

        TrackerResult result = newService(client).fetchHistory(AUTH, IMEI, "2026-06-01", "2026-06-02", "1.2.3.4", null, null, null);

        assertEquals(502, result.getHttpStatus());
    }

    @Test
    void fetchHistoryMissingAuthReturns401() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);

        TrackerResult result = newService(client).fetchHistory("", IMEI, "2026-06-01", "2026-06-02", "1.2.3.4", null, null, null);

        assertEquals(401, result.getHttpStatus());
        verify(client, never()).findDevicesByUniqueId(any(), any());
    }
}
