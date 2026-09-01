package org.traccar.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.traccar.model.Position;
import org.traccar.model.Task;
import org.traccar.storage.Storage;
import org.traccar.storage.query.Request;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

class TaskProgressManagerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Storage storage = mock(Storage.class);
    private final TaskProgressManager manager = new TaskProgressManager(objectMapper, storage, task -> { });

    @Test
    void advancesOnlyTheFirstUnreachedWaypoint() throws Exception {
        Task task = task("[{\"latitude\":0,\"longitude\":0},{\"latitude\":1,\"longitude\":1}]");

        manager.evaluate(task, position(1, 1));
        assertFalse(status(task, 0).get("reached").equals(true));
        assertFalse(status(task, 1).get("reached").equals(true));

        manager.evaluate(task, position(0, 0));
        assertTrue((Boolean) status(task, 0).get("reached"));
        assertFalse(status(task, 1).get("reached").equals(true));
    }

    @Test
    void ignoresPositionsOutsideRadius() throws Exception {
        Task task = task("[{\"latitude\":0,\"longitude\":0}]");
        task.setReachRadius(10);

        manager.evaluate(task, position(0.001, 0));

        assertFalse((Boolean) status(task, 0).get("reached"));
    }

    @Test
    void completesWhenFinalWaypointIsReached() throws Exception {
        Task task = task("[{\"latitude\":0,\"longitude\":0}]");
        Position position = position(0, 0);

        manager.evaluate(task, position);

        assertEquals(Task.TaskStatus.COMPLETED.name(), task.getStatus());
        assertTrue(task.getCompletedAt() > 0);
    }

    @Test
    void ignoresTasksThatAreNotInProgress() throws Exception {
        Task task = task("[{\"latitude\":0,\"longitude\":0}]");
        task.setStatus(Task.TaskStatus.PENDING.name());
        manager.evaluate(task, position(0, 0));

        assertFalse((Boolean) status(task, 0).get("reached"));
        assertEquals(Task.TaskStatus.PENDING.name(), task.getStatus());
    }

    @Test
    void ignoresInvalidCoordinatesAndRadius() throws Exception {
        Task task = task("[{\"latitude\":0,\"longitude\":0}]");
        task.setReachRadius(0);
        Position position = position(0, 0);
        position.setLatitude(Double.NaN);

        manager.evaluate(task, position);

        assertFalse((Boolean) status(task, 0).get("reached"));
    }

    @Test
    void preservesExistingReachedTimestamp() throws Exception {
        Task task = task("[{\"latitude\":0,\"longitude\":0}]");
        task.setWaypointStatus("[{\"reached\":true,\"reachedAt\":1234}]");
        task.setStatus(Task.TaskStatus.IN_PROGRESS.name());

        manager.evaluate(task, position(0, 0));

        assertEquals(1234, ((Number) status(task, 0).get("reachedAt")).longValue());
    }

    @Test
    void persistsReachedWaypointForMatchingDevice() throws Exception {
        Task task = task("[{\"latitude\":0,\"longitude\":0}]");
        task.setId(15L);
        Position position = position(0, 0);
        position.setDeviceId(8L);
        when(storage.getObjects(eq(Task.class), any(Request.class))).thenReturn(List.of(task));

        manager.process(position);

        verify(storage).updateObject(eq(task), any(Request.class));
    }

    @Test
    void doesNotPersistMissesOrNonActiveTasks() throws Exception {
        Task task = task("[{\"latitude\":0,\"longitude\":0}]");
        task.setStatus(Task.TaskStatus.PENDING.name());
        Position position = position(0.01, 0);
        position.setDeviceId(8L);
        when(storage.getObjects(eq(Task.class), any(Request.class))).thenReturn(List.of(task));

        manager.process(position);

        verify(storage, never()).updateObject(any(), any(Request.class));
    }

    private Task task(String waypoints) throws Exception {
        Task task = new Task();
        task.setStatus(Task.TaskStatus.IN_PROGRESS.name());
        task.setReachRadius(100);
        task.setWaypoints(waypoints);
        List<?> parsed = objectMapper.readValue(waypoints, List.class);
        task.setWaypointStatus(objectMapper.writeValueAsString(
                parsed.stream().map(value -> Map.of("reached", false)).toList()));
        return task;
    }

    private Position position(double latitude, double longitude) {
        Position position = new Position();
        position.setLatitude(latitude);
        position.setLongitude(longitude);
        return position;
    }

    private Map<String, Object> status(Task task, int index) throws Exception {
        List<Map<String, Object>> statuses = objectMapper.readValue(
                task.getWaypointStatus(), new TypeReference<>() { });
        return statuses.get(index);
    }
}
