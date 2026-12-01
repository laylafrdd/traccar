package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

public class TrackerHistorySerializationTest {

    private BigDecimal[] lonLat(String lon, String lat) {
        return new BigDecimal[]{new BigDecimal(lon), new BigDecimal(lat)};
    }

    @Test
    void serializesGeoJsonShape() throws Exception {
        GeoLineString path = new GeoLineString(List.of(
                lonLat("110.771138", "-7.027128"),
                lonLat("110.766691", "-7.020135")));
        TrackerHistory history = new TrackerHistory();
        history.setPath(path);
        history.setStartPoint(new GeoPoint(lonLat("110.771138", "-7.027128")));
        history.setEndPoint(new GeoPoint(lonLat("110.766691", "-7.020135")));

        String json = new ObjectMapper().writeValueAsString(
                TrackerHistoryResponse.success("Data riwayat rute GPS berhasil diambil", history));

        assertTrue(json.contains("\"type\":\"LineString\""), json);
        assertTrue(json.contains("\"type\":\"Point\""), json);
        assertTrue(json.contains("\"start_point\""), json);
        assertTrue(json.contains("\"end_point\""), json);
        assertTrue(json.indexOf("\"gpsId\"") < 0, json);
        assertTrue(json.contains("\"coordinates\":[[110.771138,-7.027128]"), json);
    }

    @Test
    void pointsAppearAfterGeometryAndEmptyPointsSerializeAsArray() throws Exception {
        TrackerHistory history = new TrackerHistory();
        history.setPath(new GeoLineString(List.of()));

        String json = new ObjectMapper().writeValueAsString(
                TrackerHistoryResponse.success("m", history));

        assertTrue(json.contains("\"coordinates\":[]"), json);
        assertTrue(json.contains("\"points\":[]"), json);
        assertTrue(json.indexOf("start_point") < 0, json);
        assertTrue(json.indexOf("end_point") < 0, json);
    }
}
