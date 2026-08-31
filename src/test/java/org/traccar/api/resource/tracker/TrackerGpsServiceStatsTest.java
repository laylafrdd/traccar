package org.traccar.api.resource.tracker;

import org.junit.jupiter.api.Test;
import org.traccar.api.resource.tracker.TraccarApiClient.TraccarApiException;
import org.traccar.api.resource.tracker.TrackerGpsService.TrackerStatsResult;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class TrackerGpsServiceStatsTest {

    private static final String AUTH = "Bearer test-token";

    private TrackerGpsService newService(TraccarApiClient client) {
        return new TrackerGpsService(client);
    }

    private TraccarDeviceDto device(long id, String status) {
        TraccarDeviceDto d = new TraccarDeviceDto();
        d.setId(id);
        d.setStatus(status);
        return d;
    }

    private TraccarPositionDto position(double speed, Map<String, Object> attributes) {
        TraccarPositionDto p = new TraccarPositionDto();
        p.setSpeed(speed);
        p.setAttributes(attributes);
        return p;
    }

    @Test
    void fetchStatsCountsFleet() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findAllDevices(AUTH)).thenReturn(List.of(
                device(1, "online"),
                device(2, "online"),
                device(3, "online"),
                device(4, "offline")));
        when(client.findLatestPositions(AUTH)).thenReturn(List.of(
                position(0, Map.<String, Object>of("motion", true)),
                position(12.5, Map.<String, Object>of()),
                position(0, Map.<String, Object>of())));

        TrackerStatsResult result = newService(client).fetchStats(AUTH, "1.2.3.4");

        assertEquals(200, result.getHttpStatus());
        TrackerStatsResponse body = (TrackerStatsResponse) result.getBody();
        assertTrue(body.isSuccess());
        assertEquals("4", body.getData().getTotalGps());
        assertEquals("3", body.getData().getOnline());
        assertEquals("1", body.getData().getOffline());
        assertEquals("2", body.getData().getMoving());
        assertEquals("2", body.getData().getParking());
        verify(client).findAllDevices(AUTH);
        verify(client).findLatestPositions(AUTH);
    }

    @Test
    void fetchStatsMissingAuthReturns401() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);

        TrackerStatsResult result = newService(client).fetchStats("  ", "1.2.3.4");

        assertEquals(401, result.getHttpStatus());
        verify(client, never()).findAllDevices(any());
        verify(client, never()).findLatestPositions(any());
    }

    @Test
    void fetchStatsPropagatesTraccarError() throws Exception {
        TraccarApiClient client = mock(TraccarApiClient.class);
        when(client.findAllDevices(AUTH)).thenThrow(new TraccarApiException("down", 502));

        TrackerStatsResult result = newService(client).fetchStats(AUTH, "1.2.3.4");

        assertEquals(502, result.getHttpStatus());
    }
}
