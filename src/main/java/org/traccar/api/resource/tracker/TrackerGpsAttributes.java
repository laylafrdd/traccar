package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({"device_name", "gps_valid", "tracker_battery", "is_parking", "poi_distance", "poi_inside"})
public class TrackerGpsAttributes {

    @JsonProperty("device_name")
    private String deviceName;
    @JsonProperty("gps_valid")
    private boolean gpsValid;
    @JsonProperty("tracker_battery")
    private Integer trackerBattery;
    @JsonProperty("is_parking")
    private boolean parking;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("poi_distance")
    private Integer poiDistance;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("poi_inside")
    private Boolean poiInside;

    @JsonProperty("device_name")
    public String getDeviceName() {
        return deviceName;
    }

    public void setDeviceName(String deviceName) {
        this.deviceName = deviceName;
    }

    @JsonProperty("gps_valid")
    public boolean isGpsValid() {
        return gpsValid;
    }

    public void setGpsValid(boolean gpsValid) {
        this.gpsValid = gpsValid;
    }

    @JsonProperty("tracker_battery")
    public Integer getTrackerBattery() {
        return trackerBattery;
    }

    public void setTrackerBattery(Integer trackerBattery) {
        this.trackerBattery = trackerBattery;
    }

    @JsonProperty("is_parking")
    public boolean isParking() {
        return parking;
    }

    public void setParking(boolean parking) {
        this.parking = parking;
    }

    @JsonProperty("poi_distance")
    public Integer getPoiDistance() {
        return poiDistance;
    }

    public void setPoiDistance(Integer poiDistance) {
        this.poiDistance = poiDistance;
    }

    @JsonProperty("poi_inside")
    public Boolean getPoiInside() {
        return poiInside;
    }

    public void setPoiInside(Boolean poiInside) {
        this.poiInside = poiInside;
    }
}
