package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

public class TrackerGpsPositionSerializationTest {

    @Test
    void serializesGpsIdKeyInSnakeCaseAndOrder() throws Exception {
        TrackerGpsPosition pos = new TrackerGpsPosition();
        pos.setTime("2026-06-12 06:35:52+07");
        pos.setGpsId("860350042979672");
        pos.setSpeed("16");

        String json = new ObjectMapper().writeValueAsString(pos);

        assertTrue(json.contains("\"gps_id\":\"860350042979672\""),
                "expected snake_case gps_id key, got: " + json);
        assertTrue(json.indexOf("\"gpsId\"") < 0, "must not emit camelCase gpsId, got: " + json);
        assertTrue(json.indexOf("\"time\"") < json.indexOf("\"gps_id\""),
                "gps_id must come after time, got: " + json);
    }
}
