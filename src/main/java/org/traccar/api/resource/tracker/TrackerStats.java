package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({"total_gps", "online", "offline", "parking", "moving"})
public class TrackerStats {

    @JsonProperty("total_gps")
    private String totalGps;
    private String online;
    private String offline;
    private String parking;
    private String moving;

    public String getTotalGps() {
        return totalGps;
    }

    public void setTotalGps(String totalGps) {
        this.totalGps = totalGps;
    }

    public String getOnline() {
        return online;
    }

    public void setOnline(String online) {
        this.online = online;
    }

    public String getOffline() {
        return offline;
    }

    public void setOffline(String offline) {
        this.offline = offline;
    }

    public String getParking() {
        return parking;
    }

    public void setParking(String parking) {
        this.parking = parking;
    }

    public String getMoving() {
        return moving;
    }

    public void setMoving(String moving) {
        this.moving = moving;
    }
}
