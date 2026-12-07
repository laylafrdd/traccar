package org.traccar.task;

import java.util.ArrayList;
import java.util.List;

import org.traccar.helper.DistanceCalculator;
import org.traccar.model.Task;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Codec and validator for the task waypoint ({@code waypoints}) and status ({@code waypointstatus}) JSON columns.
 */
public final class TaskWaypoints {

    public static final int MAX_WAYPOINTS = 50;
    public static final int MAX_LABEL_LENGTH = 128;
    public static final int MAX_NOTE_LENGTH = 500;
    public static final int MAX_NAME_LENGTH = 128;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final TypeReference<List<Waypoint>> WAYPOINTS_TYPE = new TypeReference<>() { };
    private static final TypeReference<List<WaypointStatus>> STATUSES_TYPE = new TypeReference<>() { };

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Waypoint(Double latitude, Double longitude, String label, String note) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record WaypointStatus(boolean reached, Long reachedAt) {

        static WaypointStatus unreached() {
            return new WaypointStatus(false, null);
        }

    }

    private TaskWaypoints() {
    }

    static List<Waypoint> readWaypoints(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<Waypoint> waypoints = MAPPER.readValue(json, WAYPOINTS_TYPE);
            return waypoints != null ? waypoints : new ArrayList<>();
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid waypoints", e);
        }
    }

    static List<WaypointStatus> readStatuses(String json, int size) {
        List<WaypointStatus> stored = null;
        if (json != null && !json.isBlank()) {
            try {
                stored = MAPPER.readValue(json, STATUSES_TYPE);
            } catch (JsonProcessingException e) {
                throw new IllegalArgumentException("Invalid waypoint status", e);
            }
        }
        List<WaypointStatus> result = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            WaypointStatus status = stored != null && i < stored.size() ? stored.get(i) : null;
            result.add(status != null ? status : WaypointStatus.unreached());
        }
        return result;
    }

    static List<Waypoint> canonicalize(List<Waypoint> waypoints) {
        List<Waypoint> result = new ArrayList<>(waypoints.size());
        for (Waypoint waypoint : waypoints) {
            result.add(new Waypoint(waypoint.latitude(), waypoint.longitude(),
                    trimToNull(waypoint.label()), trimToNull(waypoint.note())));
        }
        return result;
    }

    static void validate(List<Waypoint> canonical, int lockedPrefix) {
        if (canonical == null || canonical.isEmpty() || canonical.size() > MAX_WAYPOINTS) {
            throw new IllegalArgumentException("Task must have between 1 and " + MAX_WAYPOINTS + " waypoints");
        }
        for (int i = 0; i < canonical.size(); i++) {
            Waypoint waypoint = canonical.get(i);
            if (!validCoordinate(waypoint.latitude(), 90) || !validCoordinate(waypoint.longitude(), 180)) {
                throw new IllegalArgumentException("Invalid waypoint coordinates");
            }
            if (i >= lockedPrefix) {
                if (waypoint.label() == null) {
                    throw new IllegalArgumentException("Waypoint label is required");
                }
                if (waypoint.label().length() > MAX_LABEL_LENGTH) {
                    throw new IllegalArgumentException("Waypoint label is too long");
                }
                if (waypoint.note() != null && waypoint.note().length() > MAX_NOTE_LENGTH) {
                    throw new IllegalArgumentException("Waypoint note is too long");
                }
            }
        }
    }

    static void validateTaskFields(Task task) {
        String name = task.getName() != null ? task.getName().trim() : "";
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("Invalid task name");
        }
        if (!Double.isFinite(task.getReachRadius()) || task.getReachRadius() <= 0) {
            throw new IllegalArgumentException("Invalid reach radius");
        }
        if (task.getDeviceId() <= 0) {
            throw new IllegalArgumentException("Invalid device");
        }
    }

    static int reachedPrefix(List<WaypointStatus> statuses) {
        int count = 0;
        while (count < statuses.size() && statuses.get(count).reached()) {
            count++;
        }
        return count;
    }

    static String write(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean within(Waypoint waypoint, double latitude, double longitude, double radius) {
        return DistanceCalculator.distance(latitude, longitude, waypoint.latitude(), waypoint.longitude()) <= radius;
    }

    private static boolean validCoordinate(Double value, double limit) {
        return value != null && Double.isFinite(value) && Math.abs(value) <= limit;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

}
