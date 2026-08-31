package org.traccar.api.resource.tracker;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class TrackerHistoryResponse {

    private boolean success;
    private String message;
    private TrackerHistory data;

    public TrackerHistoryResponse() {
    }

    public TrackerHistoryResponse(boolean success, String message, TrackerHistory data) {
        this.success = success;
        this.message = message;
        this.data = data;
    }

    public static TrackerHistoryResponse success(String message, TrackerHistory data) {
        return new TrackerHistoryResponse(true, message, data);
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

    public TrackerHistory getData() {
        return data;
    }

    public void setData(TrackerHistory data) {
        this.data = data;
    }
}
