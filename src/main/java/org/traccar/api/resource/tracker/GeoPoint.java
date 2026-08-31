package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.math.BigDecimal;

@JsonPropertyOrder({"type", "coordinates"})
public class GeoPoint {

    private final String type = "Point";
    private final BigDecimal[] coordinates;

    public GeoPoint(BigDecimal[] coordinates) {
        this.coordinates = coordinates;
    }

    public String getType() {
        return type;
    }

    public BigDecimal[] getCoordinates() {
        return coordinates;
    }
}
