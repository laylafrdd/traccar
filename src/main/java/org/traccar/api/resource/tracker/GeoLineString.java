package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.math.BigDecimal;
import java.util.List;

@JsonPropertyOrder({"type", "coordinates"})
public class GeoLineString {

    private final String type = "LineString";
    private final List<BigDecimal[]> coordinates;

    public GeoLineString(List<BigDecimal[]> coordinates) {
        this.coordinates = coordinates;
    }

    public String getType() {
        return type;
    }

    public List<BigDecimal[]> getCoordinates() {
        return coordinates;
    }
}
