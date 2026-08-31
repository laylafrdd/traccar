package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class TrackerGpsResponse {

    private boolean success;
    private String message;
    private List<TrackerGpsPosition> data;
    private String error;

    public TrackerGpsResponse() {
    }

    public TrackerGpsResponse(boolean success, String message, List<TrackerGpsPosition> data) {
        this.success = success;
        this.message = message;
        this.data = data;
    }

    public static TrackerGpsResponse error(String message) {
        TrackerGpsResponse response = new TrackerGpsResponse();
        response.setSuccess(false);
        response.setMessage(message);
        return response;
    }

    public static TrackerGpsResponse success(String message, List<TrackerGpsPosition> data) {
        return new TrackerGpsResponse(true, message, data);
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

    public List<TrackerGpsPosition> getData() {
        return data;
    }

    public void setData(List<TrackerGpsPosition> data) {
        this.data = data;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }
}
