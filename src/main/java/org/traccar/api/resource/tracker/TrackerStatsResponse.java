package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class TrackerStatsResponse {

    private boolean success;
    private String message;
    private TrackerStats data;

    public TrackerStatsResponse() {
    }

    public TrackerStatsResponse(boolean success, String message, TrackerStats data) {
        this.success = success;
        this.message = message;
        this.data = data;
    }

    public static TrackerStatsResponse success(String message, TrackerStats data) {
        return new TrackerStatsResponse(true, message, data);
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public TrackerStats getData() {
        return data;
    }

    public void setData(TrackerStats data) {
        this.data = data;
    }
}
