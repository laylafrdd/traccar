package org.traccar.api.resource.tracker;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TrackerGpsAttributesTest {

    private TraccarPositionDto pos(boolean valid, double speedKnots, Map<String, Object> attrs) {
        TraccarPositionDto p = new TraccarPositionDto();
        p.setValid(valid);
        p.setSpeed(speedKnots);
        p.setAttributes(attrs);
        return p;
    }

    @Test
    void buildsCuratedAttributesFromPositionAndDevice() {
        TraccarPositionDto p = pos(true, 5.0, Map.of("batteryLevel", 80, "motion", true));

        TrackerGpsPosition out = TrackerPositionTransformer.transform(p, "IMEI-1", "Truk 1");
        TrackerGpsAttributes a = out.getAttributes();

        assertEquals("Truk 1", a.getDeviceName());
        assertTrue(a.isGpsValid());
        assertEquals(Integer.valueOf(80), a.getTrackerBattery());
        assertFalse(a.isParking()); // motion=true -> not parking
    }

    @Test
    void batteryNullWhenAbsentAndParkingFallsBackToSpeed() {
        TraccarPositionDto p = pos(false, 0.0, Map.of()); // no batteryLevel, no motion, speed 0

        TrackerGpsPosition out = TrackerPositionTransformer.transform(p, "IMEI-1", "Truk 1");
        TrackerGpsAttributes a = out.getAttributes();

        assertNull(a.getTrackerBattery());
        assertFalse(a.isGpsValid());
        assertTrue(a.isParking()); // no motion attr, speed 0 -> parking
    }

    @Test
    void serializesSnakeCaseKeys() throws Exception {
        TraccarPositionDto p = pos(true, 0.0, Map.of("motion", false));
        TrackerGpsPosition out = TrackerPositionTransformer.transform(p, "IMEI-1", "Truk 1");

        String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(out.getAttributes());

        assertTrue(json.contains("\"device_name\":\"Truk 1\""), json);
        assertTrue(json.contains("\"gps_valid\":true"), json);
        assertTrue(json.contains("\"is_parking\":true"), json); // motion=false -> parking
        assertTrue(json.contains("\"tracker_battery\":null"), json);
    }

    @Test
    void poiFieldsOmittedWhenNotSet() throws Exception {
        TraccarPositionDto p = pos(true, 0.0, Map.of());
        TrackerGpsPosition out = TrackerPositionTransformer.transform(p, "IMEI-1", "Truk 1");

        String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(out.getAttributes());

        assertTrue(json.indexOf("poi_distance") < 0, json);
        assertTrue(json.indexOf("poi_inside") < 0, json);
    }

    @Test
    void poiFieldsSerializedWhenSet() throws Exception {
        TraccarPositionDto p = pos(true, 0.0, Map.of());
        TrackerGpsPosition out = TrackerPositionTransformer.transform(p, "IMEI-1", "Truk 1");
        out.getAttributes().setPoiDistance(500);
        out.getAttributes().setPoiInside(false);

        String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(out.getAttributes());

        assertTrue(json.contains("\"poi_distance\":500"), json);
        assertTrue(json.contains("\"poi_inside\":false"), json);
    }
}
