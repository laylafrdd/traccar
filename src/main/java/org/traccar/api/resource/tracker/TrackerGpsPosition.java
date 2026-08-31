package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({
        "time",
        "gps_id",
        "latitude",
        "longitude",
        "altitude",
        "speed",
        "course",
        "attributes"
})
public class TrackerGpsPosition {

    private String time;
    @JsonProperty("gps_id")
    private String gpsId;
    private String latitude;
    private String longitude;
    private String altitude;
    private String speed;
    private String course;
    private TrackerGpsAttributes attributes;

    public String getTime() {
        return time;
    }

    public void setTime(String time) {
        this.time = time;
    }

    public String getGpsId() {
        return gpsId;
    }

    public void setGpsId(String gpsId) {
        this.gpsId = gpsId;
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

    public String getAltitude() {
        return altitude;
    }

    public void setAltitude(String altitude) {
        this.altitude = altitude;
    }

    public String getSpeed() {
        return speed;
    }

    public void setSpeed(String speed) {
        this.speed = speed;
    }

    public String getCourse() {
        return course;
    }

    public void setCourse(String course) {
        this.course = course;
    }

    public TrackerGpsAttributes getAttributes() {
        return attributes;
    }

    public void setAttributes(TrackerGpsAttributes attributes) {
        this.attributes = attributes;
    }
}
