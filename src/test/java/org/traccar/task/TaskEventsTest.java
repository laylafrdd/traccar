package org.traccar.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.traccar.database.NotificationManager;
import org.traccar.model.Event;
import org.traccar.model.Permission;
import org.traccar.model.Position;
import org.traccar.model.Task;
import org.traccar.model.Task.TaskStatus;
import org.traccar.model.User;
import org.traccar.session.ConnectionManager;
import org.traccar.storage.DatabaseStorage;
import org.traccar.storage.StorageException;
import org.traccar.storage.query.Columns;
import org.traccar.storage.query.Condition;
import org.traccar.storage.query.Request;
import org.traccar.task.TaskWaypoints.WaypointStatus;

import com.fasterxml.jackson.databind.ObjectMapper;

class TaskEventsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final double[] STOP_1 = {-6.2, 106.8};
    private static final double[] STOP_2 = {-6.21, 106.81};
    private static final double[] FAR = {-7.5, 110.0};

    private static DatabaseStorage storage;
    private static long deviceId;
    private static long userId;

    private NotificationManager notificationManager;
    private TaskService service;

    @BeforeAll
    static void setUpDatabase() throws StorageException {
        DataSource dataSource = TaskTestDatabase.create();
        storage = TaskTestDatabase.storage(dataSource);
        deviceId = TaskTestDatabase.addDevice(storage, "task-events-device");
        userId = TaskTestDatabase.addUser(storage, "events@example.com", false);
    }

    @BeforeEach
    void setUpService() {
        notificationManager = mock(NotificationManager.class);
        service = new TaskService(storage, mock(ConnectionManager.class), notificationManager);
    }

    private static Map<String, Object> stop(double[] coordinates, String label) {
        Map<String, Object> stop = new LinkedHashMap<>();
        stop.put("latitude", coordinates[0]);
        stop.put("longitude", coordinates[1]);
        if (label != null) {
            stop.put("label", label);
        }
        return stop;
    }

    @SafeVarargs
    private static long insertTask(String status, Map<String, Object>... stops) throws Exception {
        List<WaypointStatus> statuses = new ArrayList<>();
        for (int i = 0; i < stops.length; i++) {
            statuses.add(WaypointStatus.unreached());
        }
        Task task = new Task();
        task.setName("Delivery");
        task.setDeviceId(deviceId);
        task.setReachRadius(100);
        task.setStatus(status);
        task.setWaypoints(MAPPER.writeValueAsString(Arrays.asList(stops)));
        task.setWaypointStatus(TaskWaypoints.write(statuses));
        task.setCreatedAt(System.currentTimeMillis());
        long id = storage.addObject(task, new Request(new Columns.Exclude("id")));
        storage.addPermission(new Permission(User.class, userId, Task.class, id));
        return id;
    }

    private static long twoStopTask(String status) throws Exception {
        return insertTask(status, stop(STOP_1, "Warehouse"), stop(STOP_2, "Shop"));
    }

    private static Task load(long id) throws StorageException {
        return storage.getObject(Task.class, new Request(new Columns.All(), new Condition.Equals("id", id)));
    }

    private static Position position(double[] coordinates, long id) {
        Position position = new Position();
        position.setId(id);
        position.setDeviceId(deviceId);
        position.setFixTime(new Date());
        position.setLatitude(coordinates[0]);
        position.setLongitude(coordinates[1]);
        return position;
    }

    @SuppressWarnings("unchecked")
    private Map<Event, Position> raised() {
        ArgumentCaptor<Map<Event, Position>> captor = ArgumentCaptor.forClass(Map.class);
        verify(notificationManager, atLeastOnce()).updateEvents(captor.capture());
        Map<Event, Position> events = new LinkedHashMap<>();
        captor.getAllValues().forEach(events::putAll);
        return events;
    }

    private static List<String> types(Map<Event, Position> events) {
        return events.keySet().stream().map(Event::getType).toList();
    }

    private static void assertTaskAttributes(Event event, long taskId) {
        assertEquals(deviceId, event.getDeviceId());
        assertEquals(taskId, event.getLong("taskId"));
        assertEquals("Delivery", event.getString("taskName"));
        assertNotNull(event.getEventTime());
    }

    @Test
    void startRaisesTaskStarted() throws Exception {
        long id = twoStopTask(TaskStatus.PENDING.name());

        service.start(id);

        Map<Event, Position> events = raised();
        assertEquals(List.of(Event.TYPE_TASK_STARTED), types(events));
        Event event = events.keySet().iterator().next();
        assertTaskAttributes(event, id);
        assertNull(events.get(event));
        assertEquals(0, event.getPositionId());
    }

    @Test
    void gpsReachOfIntermediateStopRaisesWaypointReachedWithPosition() throws Exception {
        long id = twoStopTask(TaskStatus.IN_PROGRESS.name());
        Position position = position(STOP_1, 501);

        service.applyPosition(id, position);

        Map<Event, Position> events = raised();
        assertEquals(List.of(Event.TYPE_TASK_WAYPOINT_REACHED), types(events));
        Event event = events.keySet().iterator().next();
        assertTaskAttributes(event, id);
        assertEquals(1, event.getInteger("waypointNumber"));
        assertEquals("Warehouse", event.getString("waypointLabel"));
        assertEquals(position.getId(), event.getPositionId());
        assertSame(position, events.get(event));
    }

    @Test
    void gpsReachOfLastStopRaisesReachedThenCompleted() throws Exception {
        long id = twoStopTask(TaskStatus.IN_PROGRESS.name());
        service.applyPosition(id, position(STOP_1, 601));
        notificationManager = mock(NotificationManager.class);
        service = new TaskService(storage, mock(ConnectionManager.class), notificationManager);
        Position position = position(STOP_2, 602);

        service.applyPosition(id, position);

        Map<Event, Position> events = raised();
        assertEquals(List.of(Event.TYPE_TASK_WAYPOINT_REACHED, Event.TYPE_TASK_COMPLETED), types(events));
        for (Event event : events.keySet()) {
            assertTaskAttributes(event, id);
            assertEquals(position.getId(), event.getPositionId());
            assertSame(position, events.get(event));
        }
        Event reached = events.keySet().iterator().next();
        assertEquals(2, reached.getInteger("waypointNumber"));
        assertEquals("Shop", reached.getString("waypointLabel"));
    }

    @Test
    void manualReachOfLastStopRaisesReachedThenCompletedWithoutPosition() throws Exception {
        long id = insertTask(TaskStatus.IN_PROGRESS.name(), stop(STOP_1, "Only"));

        service.markWaypointReached(id, 0);

        Map<Event, Position> events = raised();
        assertEquals(List.of(Event.TYPE_TASK_WAYPOINT_REACHED, Event.TYPE_TASK_COMPLETED), types(events));
        for (Event event : events.keySet()) {
            assertTaskAttributes(event, id);
            assertNull(events.get(event));
            assertEquals(0, event.getPositionId());
        }
    }

    @Test
    void completeRaisesTaskCompleted() throws Exception {
        long id = twoStopTask(TaskStatus.IN_PROGRESS.name());

        service.complete(id);

        Map<Event, Position> events = raised();
        assertEquals(List.of(Event.TYPE_TASK_COMPLETED), types(events));
        assertTaskAttributes(events.keySet().iterator().next(), id);
    }

    @Test
    void cancelRaisesTaskCancelled() throws Exception {
        long id = twoStopTask(TaskStatus.PENDING.name());

        service.cancel(id);

        Map<Event, Position> events = raised();
        assertEquals(List.of(Event.TYPE_TASK_CANCELLED), types(events));
        assertTaskAttributes(events.keySet().iterator().next(), id);
    }

    @Test
    void failedOrIgnoredTransitionsRaiseNothing() throws Exception {
        long completed = twoStopTask(TaskStatus.COMPLETED.name());
        assertThrows(IllegalArgumentException.class, () -> service.start(completed));

        long inProgress = twoStopTask(TaskStatus.IN_PROGRESS.name());
        assertThrows(IllegalArgumentException.class, () -> service.markWaypointReached(inProgress, 1));

        service.applyPosition(inProgress, position(FAR, 701));

        long cancelled = twoStopTask(TaskStatus.CANCELLED.name());
        service.applyPosition(cancelled, position(STOP_1, 702));

        verify(notificationManager, never()).updateEvents(any());
    }

    @Test
    void unlabeledStopOmitsWaypointLabel() throws Exception {
        long id = insertTask(TaskStatus.IN_PROGRESS.name(), stop(STOP_1, null), stop(STOP_2, null));

        service.markWaypointReached(id, 0);

        Event event = raised().keySet().iterator().next();
        assertEquals(Event.TYPE_TASK_WAYPOINT_REACHED, event.getType());
        assertEquals(1, event.getInteger("waypointNumber"));
        assertFalse(event.hasAttribute("waypointLabel"));
    }

    @Test
    void notificationFailureDoesNotFailTransition() throws Exception {
        doThrow(new RuntimeException("boom")).when(notificationManager).updateEvents(any());
        long id = twoStopTask(TaskStatus.PENDING.name());

        Task task = service.start(id);

        assertEquals(TaskStatus.IN_PROGRESS.name(), task.getStatus());
        assertEquals(TaskStatus.IN_PROGRESS.name(), load(id).getStatus());
    }

    @Test
    @SuppressWarnings("unchecked")
    void failedReachedEventStillRaisesCompleted() throws Exception {
        doThrow(new RuntimeException("boom")).doNothing().when(notificationManager).updateEvents(any());
        long id = insertTask(TaskStatus.IN_PROGRESS.name(), stop(STOP_1, "Only"));

        service.markWaypointReached(id, 0);

        ArgumentCaptor<Map<Event, Position>> captor = ArgumentCaptor.forClass(Map.class);
        verify(notificationManager, times(2)).updateEvents(captor.capture());
        assertEquals(List.of(List.of(Event.TYPE_TASK_WAYPOINT_REACHED), List.of(Event.TYPE_TASK_COMPLETED)),
                captor.getAllValues().stream().map(TaskEventsTest::types).toList());
        assertEquals(TaskStatus.COMPLETED.name(), load(id).getStatus());
    }

    @Test
    void publishFailureStillRaisesEvent() throws Exception {
        ConnectionManager connectionManager = mock(ConnectionManager.class);
        doThrow(new RuntimeException("socket down")).when(connectionManager).updateTask(any(), any(Task.class));
        service = new TaskService(storage, connectionManager, notificationManager);
        long id = twoStopTask(TaskStatus.PENDING.name());

        service.start(id);

        assertEquals(List.of(Event.TYPE_TASK_STARTED), types(raised()));
    }

}
