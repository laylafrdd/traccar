package org.traccar.task;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.traccar.helper.DistanceCalculator;
import org.traccar.model.Position;
import org.traccar.model.Task;
import org.traccar.storage.Storage;
import org.traccar.storage.StorageException;
import org.traccar.storage.query.Columns;
import org.traccar.storage.query.Condition;
import org.traccar.storage.query.Request;
import org.traccar.session.ConnectionManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

public class TaskProgressManager {

    private static final Logger LOGGER = LoggerFactory.getLogger(TaskProgressManager.class);

    @FunctionalInterface
    public interface TaskUpdatePublisher {
        void publish(Task task);
    }

    private final ObjectMapper objectMapper;
    private final Storage storage;
    private final TaskUpdatePublisher publisher;

    public TaskProgressManager(ObjectMapper objectMapper) {
        this(objectMapper, null, task -> { });
    }

    @jakarta.inject.Inject
    public TaskProgressManager(ObjectMapper objectMapper, Storage storage, ConnectionManager connectionManager) {
        this(objectMapper, storage, task -> connectionManager.updateTask(Set.of(), task));
    }

    public TaskProgressManager(ObjectMapper objectMapper, Storage storage, TaskUpdatePublisher publisher) {
        this.objectMapper = objectMapper;
        this.storage = storage;
        this.publisher = publisher;
    }

    public void process(Position position) throws StorageException {
        if (storage == null || position == null) {
            return;
        }
        for (Task task : storage.getObjects(Task.class, new Request(
                new Columns.All(), new Condition.Equals("deviceId", position.getDeviceId())))) {
            if (!Task.TaskStatus.IN_PROGRESS.name().equals(task.getStatus())) {
                continue;
            }
            try {
                if (!normalizeStatus(task)) {
                    continue;
                }
                String beforeStatus = task.getWaypointStatus();
                String beforeTaskStatus = task.getStatus();
                long beforeCompletedAt = task.getCompletedAt();
                evaluate(task, position);
                if (!beforeStatus.equals(task.getWaypointStatus())
                        || !beforeTaskStatus.equals(task.getStatus())
                        || beforeCompletedAt != task.getCompletedAt()) {
                    storage.updateObject(task, new Request(
                            new Columns.All(), new Condition.Equals("id", task.getId())));
                    publisher.publish(task);
                }
            } catch (Exception error) {
                LOGGER.warn("Failed to process task progress", error);
            }
        }
    }

    public void evaluate(Task task, Position position) throws Exception {
        if (!Task.TaskStatus.IN_PROGRESS.name().equals(task.getStatus())
                || position == null
                || !validCoordinate(position.getLatitude(), position.getLongitude())
                || !Double.isFinite(task.getReachRadius())
                || task.getReachRadius() <= 0) {
            return;
        }

        List<Map<String, Object>> waypoints = objectMapper.readValue(
                task.getWaypoints(), new TypeReference<>() { });
        List<Map<String, Object>> statuses = objectMapper.readValue(
                task.getWaypointStatus(), new TypeReference<>() { });
        if (waypoints == null || statuses == null || waypoints.isEmpty()
                || waypoints.size() != statuses.size()) {
            return;
        }

        int activeIndex = -1;
        for (int i = 0; i < statuses.size(); i++) {
            if (!Boolean.TRUE.equals(statuses.get(i).get("reached"))) {
                activeIndex = i;
                break;
            }
        }
        if (activeIndex < 0) {
            return;
        }

        Map<String, Object> waypoint = waypoints.get(activeIndex);
        Object latitude = waypoint.get("latitude");
        Object longitude = waypoint.get("longitude");
        if (!(latitude instanceof Number) || !(longitude instanceof Number)
                || !validCoordinate(((Number) latitude).doubleValue(), ((Number) longitude).doubleValue())) {
            return;
        }

        if (DistanceCalculator.distance(
                position.getLatitude(), position.getLongitude(),
                ((Number) latitude).doubleValue(), ((Number) longitude).doubleValue()) <= task.getReachRadius()) {
            Map<String, Object> status = statuses.get(activeIndex);
            if (!Boolean.TRUE.equals(status.get("reached"))) {
                status.put("reached", true);
                status.putIfAbsent("reachedAt", timestamp(position));
                task.setWaypointStatus(objectMapper.writeValueAsString(statuses));
                if (activeIndex == statuses.size() - 1) {
                    task.setStatus(Task.TaskStatus.COMPLETED.name());
                    task.setCompletedAt(((Number) status.get("reachedAt")).longValue());
                }
            }
        }
    }

    private boolean normalizeStatus(Task task) throws Exception {
        List<Map<String, Object>> waypoints = objectMapper.readValue(
                task.getWaypoints(), new TypeReference<>() { });
        if (waypoints == null || waypoints.isEmpty()) {
            return false;
        }
        List<Map<String, Object>> existing = task.getWaypointStatus() == null
                ? List.of() : objectMapper.readValue(task.getWaypointStatus(), new TypeReference<>() { });
        List<Map<String, Object>> normalized = new java.util.ArrayList<>();
        for (int i = 0; i < waypoints.size(); i++) {
            Map<String, Object> status = i < existing.size() && existing.get(i) != null
                    ? new java.util.HashMap<>(existing.get(i)) : new java.util.HashMap<>();
            status.putIfAbsent("reached", false);
            normalized.add(status);
        }
        String serialized = objectMapper.writeValueAsString(normalized);
        if (!serialized.equals(task.getWaypointStatus())) {
            task.setWaypointStatus(serialized);
        }
        return true;
    }

    private long timestamp(Position position) {
        return position.getFixTime() != null ? position.getFixTime().getTime() : System.currentTimeMillis();
    }

    private boolean validCoordinate(double latitude, double longitude) {
        return Double.isFinite(latitude) && Double.isFinite(longitude)
                && latitude >= -90 && latitude <= 90
                && longitude >= -180 && longitude <= 180;
    }
}
