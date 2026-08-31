package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"path", "start_point", "end_point"})
public class TrackerHistory {

    private GeoLineString path;

    @JsonProperty("start_point")
    private GeoPoint startPoint;

    @JsonProperty("end_point")
    private GeoPoint endPoint;

    public GeoLineString getPath() {
        return path;
    }

    public void setPath(GeoLineString path) {
        this.path = path;
    }

    public GeoPoint getStartPoint() {
        return startPoint;
    }

    public void setStartPoint(GeoPoint startPoint) {
        this.startPoint = startPoint;
    }

    public GeoPoint getEndPoint() {
        return endPoint;
    }

    public void setEndPoint(GeoPoint endPoint) {
        this.endPoint = endPoint;
    }
}
