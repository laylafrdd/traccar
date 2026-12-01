package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.ArrayList;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"path", "start_point", "end_point", "points"})
public class TrackerHistory {

    private GeoLineString path;

    @JsonProperty("start_point")
    private GeoPoint startPoint;

    @JsonProperty("end_point")
    private GeoPoint endPoint;

    private List<TrackerHistoryPoint> points = new ArrayList<>();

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

    public List<TrackerHistoryPoint> getPoints() {
        return points;
    }

    public void setPoints(List<TrackerHistoryPoint> points) {
        this.points = points != null ? points : new ArrayList<>();
    }
}
