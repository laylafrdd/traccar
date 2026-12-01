package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"time", "latitude", "longitude", "attributes"})
public class TrackerHistoryPoint {

    private String time;
    private String latitude;
    private String longitude;
    private TrackerGpsAttributes attributes;

    public String getTime() {
        return time;
    }

    public void setTime(String time) {
        this.time = time;
    }

    public String getLatitude() {
        return latitude;
    }

    public void setLatitude(String latitude) {
        this.latitude = latitude;
    }

    public String getLongitude() {
        return longitude;
    }

    public void setLongitude(String longitude) {
        this.longitude = longitude;
    }

    public TrackerGpsAttributes getAttributes() {
        return attributes;
    }

    public void setAttributes(TrackerGpsAttributes attributes) {
        this.attributes = attributes;
    }
}
