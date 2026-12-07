package org.traccar.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.traccar.database.NotificationManager;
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

class TaskServiceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final double[] STOP_1 = {-6.2, 106.8};
    private static final double[] STOP_2 = {-6.21, 106.81};
    private static final double[] STOP_3 = {-6.22, 106.82};

    private static DataSource dataSource;
    private static DatabaseStorage storage;
    private static long deviceId;
    private static long userA;
    private static long userB;

    private ConnectionManager connectionManager;
    private TaskService service;

    @BeforeAll
    static void setUpDatabase() throws StorageException {
        dataSource = TaskTestDatabase.create();
        storage = TaskTestDatabase.storage(dataSource);
        deviceId = TaskTestDatabase.addDevice(storage, "task-service-device");
        userA = TaskTestDatabase.addUser(storage, "a@example.com", false);
        userB = TaskTestDatabase.addUser(storage, "b@example.com", true);
    }

    @BeforeEach
    void setUpService() {
        connectionManager = mock(ConnectionManager.class);
        service = new TaskService(storage, connectionManager, mock(NotificationManager.class));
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
    private static String json(Map<String, Object>... stops) throws Exception {
        return MAPPER.writeValueAsString(Arrays.asList(stops));
    }

    private static String threeStops() throws Exception {
        return json(stop(STOP_1, "One"), stop(STOP_2, "Two"), stop(STOP_3, "Three"));
    }

    private static String unreached(int count) {
        List<WaypointStatus> statuses = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            statuses.add(WaypointStatus.unreached());
        }
        return TaskWaypoints.write(statuses);
    }

    private static long insertTask(String status, String waypoints, String waypointStatus) throws StorageException {
        Task task = new Task();
        task.setName("Delivery");
        task.setDeviceId(deviceId);
        task.setReachRadius(100);
        task.setStatus(status);
        task.setWaypoints(waypoints);
        task.setWaypointStatus(waypointStatus);
        task.setCreatedAt(System.currentTimeMillis());
        long id = storage.addObject(task, new Request(new Columns.Exclude("id")));
        storage.addPermission(new Permission(User.class, userA, Task.class, id));
        return id;
    }

    private static long insertTask(String status) throws Exception {
        return insertTask(status, threeStops(), unreached(3));
    }

    private static Task load(long id) throws StorageException {
        return storage.getObject(Task.class, new Request(new Columns.All(), new Condition.Equals("id", id)));
    }

    private static List<WaypointStatus> statuses(Task task) {
        return TaskWaypoints.readStatuses(task.getWaypointStatus(),
                TaskWaypoints.readWaypoints(task.getWaypoints()).size());
    }

    private static Position position(double[] coordinates, long fixTime) {
        Position position = new Position();
        position.setId(fixTime);
        position.setDeviceId(deviceId);
        position.setFixTime(new Date(fixTime));
        position.setLatitude(coordinates[0]);
        position.setLongitude(coordinates[1]);
        return position;
    }

    private static Task input(long id, String waypoints) {
        Task task = new Task();
        task.setId(id);
        task.setDeviceId(deviceId);
        task.setName("Edited");
        task.setReachRadius(150);
        task.setWaypoints(waypoints);
        return task;
    }

    private static Task newTask(String waypoints) {
        Task task = new Task();
        task.setName("  Morning run  ");
        task.setDeviceId(deviceId);
        task.setReachRadius(100);
        task.setWaypoints(waypoints);
        return task;
    }

    @Test
    void prepareNewInitializesServerOwnedFields() throws Exception {
        Task task = newTask("[{\"latitude\":-6.2,\"longitude\":106.8,\"label\":\"  A  \",\"reached\":true},"
                + "{\"latitude\":-6.21,\"longitude\":106.81,\"label\":\"B\",\"note\":\" gate \"}]");
        task.setStatus(TaskStatus.COMPLETED.name());
        task.setWaypointStatus("[{\"reached\":true,\"reachedAt\":5}]");
        task.setDriverToken("client-token");

        service.prepareNew(task, userA);

        assertEquals("Morning run", task.getName());
        assertEquals(TaskStatus.PENDING.name(), task.getStatus());
        assertEquals(0, task.getCompletedAt());
        assertEquals(userA, task.getCreatedBy());
        assertTrue(task.getCreatedAt() > 0);
        assertEquals(List.of(WaypointStatus.unreached(), WaypointStatus.unreached()), statuses(task));
        assertEquals("[{\"latitude\":-6.2,\"longitude\":106.8,\"label\":\"A\"},"
                + "{\"latitude\":-6.21,\"longitude\":106.81,\"label\":\"B\",\"note\":\"gate\"}]", task.getWaypoints());
        assertTrue(TaskTokens.isWellFormed(task.getDriverToken()));

        Task other = newTask(json(stop(STOP_1, "A")));
        service.prepareNew(other, userA);
        assertNotEquals(task.getDriverToken(), other.getDriverToken());
    }

    @Test
    void prepareNewRejectsInvalidInput() throws Exception {
        assertThrows(IllegalArgumentException.class,
                () -> service.prepareNew(newTask(json(stop(STOP_1, null))), userA));

        List<Map<String, Object>> many = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            many.add(stop(STOP_1, "S" + i));
        }
        assertThrows(IllegalArgumentException.class,
                () -> service.prepareNew(newTask(MAPPER.writeValueAsString(many)), userA));

        assertThrows(IllegalArgumentException.class,
                () -> service.prepareNew(newTask(json(stop(new double[] {91, 0}, "A"))), userA));

        Task blankName = newTask(json(stop(STOP_1, "A")));
        blankName.setName("   ");
        assertThrows(IllegalArgumentException.class, () -> service.prepareNew(blankName, userA));

        Task zeroRadius = newTask(json(stop(STOP_1, "A")));
        zeroRadius.setReachRadius(0);
        assertThrows(IllegalArgumentException.class, () -> service.prepareNew(zeroRadius, userA));
    }

    @Test
    void startPersistsAndPublishesToLinkedUsersOnly() throws Exception {
        long id = insertTask(TaskStatus.PENDING.name());

        Task started = service.start(id);

        assertEquals(TaskStatus.IN_PROGRESS.name(), started.getStatus());
        assertEquals(TaskStatus.IN_PROGRESS.name(), load(id).getStatus());
        verify(connectionManager).updateTask(eq(Set.of(userA)), any(Task.class));

        assertThrows(IllegalArgumentException.class, () -> service.start(id));
        verify(connectionManager, times(1)).updateTask(any(), any());

        assertNull(service.start(Long.MAX_VALUE));
    }

    @Test
    void applyPositionAdvancesSequentially() throws Exception {
        long id = insertTask(TaskStatus.IN_PROGRESS.name());

        service.applyPosition(id, position(STOP_2, 1000));
        assertEquals(unreached(3), load(id).getWaypointStatus());

        service.applyPosition(id, position(STOP_1, 2000));
        List<WaypointStatus> afterFirst = statuses(load(id));
        assertEquals(new WaypointStatus(true, 2000L), afterFirst.get(0));
        assertFalse(afterFirst.get(1).reached());

        service.applyPosition(id, position(STOP_2, 3000));
        assertEquals(new WaypointStatus(true, 3000L), statuses(load(id)).get(1));
        assertEquals(TaskStatus.IN_PROGRESS.name(), load(id).getStatus());

        service.applyPosition(id, position(STOP_3, 4000));
        Task completed = load(id);
        assertEquals(TaskStatus.COMPLETED.name(), completed.getStatus());
        assertEquals(4000L, completed.getCompletedAt());
        assertEquals(new WaypointStatus(true, 4000L), statuses(completed).get(2));
    }

    @Test
    void applyPositionOutsideRadiusChangesNothing() throws Exception {
        long id = insertTask(TaskStatus.IN_PROGRESS.name());

        service.applyPosition(id, position(new double[] {STOP_1[0] + 0.01, STOP_1[1]}, 1000));

        assertEquals(unreached(3), load(id).getWaypointStatus());
        verify(connectionManager, never()).updateTask(any(), any());
    }

    @Test
    void cancelledTaskIgnoresLaterPositions() throws Exception {
        long id = insertTask(TaskStatus.PENDING.name());
        service.start(id);
        service.cancel(id);
        clearInvocations(connectionManager);

        service.applyPosition(id, position(STOP_1, 1000));

        Task task = load(id);
        assertEquals(TaskStatus.CANCELLED.name(), task.getStatus());
        assertEquals(unreached(3), task.getWaypointStatus());
        verify(connectionManager, never()).updateTask(any(), any());
    }

    @Test
    void manualTransitionKeepsGpsProgress() throws Exception {
        long id = insertTask(TaskStatus.PENDING.name());
        service.start(id);
        service.applyPosition(id, position(STOP_1, 1234));

        service.cancel(id);

        Task task = load(id);
        assertEquals(TaskStatus.CANCELLED.name(), task.getStatus());
        assertEquals(new WaypointStatus(true, 1234L), statuses(task).get(0));
    }

    @Test
    void writesOnlyOwnColumnsGuardedByStatus() throws Exception {
        DatabaseStorage spyStorage = spy(storage);
        TaskService spyService = new TaskService(spyStorage, connectionManager, mock(NotificationManager.class));
        ArgumentCaptor<Request> captor = ArgumentCaptor.forClass(Request.class);

        long gpsId = insertTask(TaskStatus.IN_PROGRESS.name());
        spyService.applyPosition(gpsId, position(STOP_1, 1000));
        long cancelId = insertTask(TaskStatus.IN_PROGRESS.name());
        spyService.cancel(cancelId);
        long editId = insertTask(TaskStatus.PENDING.name());
        spyService.edit(input(editId, threeStops()));

        verify(spyStorage, times(3)).updateObject(any(Task.class), captor.capture());
        List<Request> requests = captor.getAllValues();

        assertEquals(List.of("waypointStatus", "status", "completedAt"), columns(requests.get(0)));
        assertStatusGuard(requests.get(0), TaskStatus.IN_PROGRESS.name());
        assertEquals(List.of("status"), columns(requests.get(1)));
        assertStatusGuard(requests.get(1), TaskStatus.IN_PROGRESS.name());
        assertFalse(columns(requests.get(2)).contains("status"));
        assertStatusGuard(requests.get(2), TaskStatus.PENDING.name());
    }

    private static List<String> columns(Request request) {
        assertInstanceOf(Columns.Include.class, request.getColumns());
        return request.getColumns().getColumns(Task.class, "set");
    }

    private static void assertStatusGuard(Request request, String status) {
        Condition.And and = assertInstanceOf(Condition.And.class, request.getCondition());
        Condition.Equals guard = assertInstanceOf(Condition.Equals.class, and.getSecond());
        assertEquals("status", guard.getColumn());
        assertEquals(status, guard.getValue());
    }

    @Test
    void markWaypointReachedOnlyAcceptsNextStop() throws Exception {
        long pending = insertTask(TaskStatus.PENDING.name());
        assertThrows(IllegalArgumentException.class, () -> service.markWaypointReached(pending, 0));

        long id = insertTask(TaskStatus.IN_PROGRESS.name());
        assertThrows(IllegalArgumentException.class, () -> service.markWaypointReached(id, 1));
        assertEquals(unreached(3), load(id).getWaypointStatus());

        service.markWaypointReached(id, 0);
        assertTrue(statuses(load(id)).get(0).reached());
        service.markWaypointReached(id, 1);
        Task done = service.markWaypointReached(id, 2);

        assertEquals(TaskStatus.COMPLETED.name(), done.getStatus());
        assertEquals(TaskStatus.COMPLETED.name(), load(id).getStatus());
        assertTrue(load(id).getCompletedAt() > 0);
        assertThrows(IllegalArgumentException.class, () -> service.markWaypointReached(id, 2));
    }

    @Test
    void pendingEditReplacesStops() throws Exception {
        long id = insertTask(TaskStatus.PENDING.name());
        String edited = json(stop(STOP_3, " Three "), stop(STOP_1, "One"), stop(new double[] {-6.3, 106.9}, "New"));

        Task saved = service.edit(input(id, edited));

        Task stored = load(id);
        assertEquals(saved.getWaypoints(), stored.getWaypoints());
        assertEquals(TaskWaypoints.write(TaskWaypoints.canonicalize(TaskWaypoints.readWaypoints(edited))),
                stored.getWaypoints());
        assertEquals(unreached(3), stored.getWaypointStatus());
        assertEquals(TaskStatus.PENDING.name(), stored.getStatus());
        assertEquals("Edited", stored.getName());
        assertEquals(150, stored.getReachRadius());
        verify(connectionManager).updateTask(eq(Set.of(userA)), any(Task.class));
    }

    @Test
    void inProgressEditKeepsReachedPrefix() throws Exception {
        String stored = json(stop(STOP_1, "One"), stop(STOP_2, "Two"));
        long id = insertTask(TaskStatus.IN_PROGRESS.name(), stored,
                "[{\"reached\":true,\"reachedAt\":777},{\"reached\":false}]");

        service.edit(input(id, json(stop(STOP_1, "One"), stop(STOP_2, "Two edited"), stop(STOP_3, "Three"))));

        Task task = load(id);
        assertEquals(TaskStatus.IN_PROGRESS.name(), task.getStatus());
        assertEquals(List.of(new WaypointStatus(true, 777L), WaypointStatus.unreached(), WaypointStatus.unreached()),
                statuses(task));
        assertTrue(task.getWaypoints().contains("Two edited"));
    }

    @Test
    void inProgressEditRejectsChangesToReachedStops() throws Exception {
        String stored = json(stop(STOP_1, "One"), stop(STOP_2, "Two"));
        long id = insertTask(TaskStatus.IN_PROGRESS.name(), stored,
                "[{\"reached\":true,\"reachedAt\":777},{\"reached\":false}]");
        Task before = load(id);

        List<String> rejected = List.of(
                json(stop(STOP_1, "Renamed"), stop(STOP_2, "Two")),
                json(stop(STOP_3, "One"), stop(STOP_2, "Two")),
                json(stop(STOP_2, "Two")),
                json(stop(STOP_2, "Two"), stop(STOP_1, "One")),
                json(stop(STOP_1, "One")));
        for (String waypoints : rejected) {
            assertThrows(IllegalArgumentException.class, () -> service.edit(input(id, waypoints)), waypoints);
        }

        Task after = load(id);
        assertEquals(before.getWaypoints(), after.getWaypoints());
        assertEquals(before.getWaypointStatus(), after.getWaypointStatus());
        assertEquals(before.getName(), after.getName());
        verify(connectionManager, never()).updateTask(any(), any());
    }

    @Test
    void finishedTasksAndDeviceChangesAreRejected() throws Exception {
        long completed = insertTask(TaskStatus.COMPLETED.name());
        long cancelled = insertTask(TaskStatus.CANCELLED.name());
        long pending = insertTask(TaskStatus.PENDING.name());

        assertThrows(IllegalArgumentException.class, () -> service.edit(input(completed, threeStops())));
        assertThrows(IllegalArgumentException.class, () -> service.edit(input(cancelled, threeStops())));
        Task moved = input(pending, threeStops());
        moved.setDeviceId(deviceId + 1000);
        assertThrows(IllegalArgumentException.class, () -> service.edit(moved));
        assertEquals("Delivery", load(pending).getName());
        assertNull(service.edit(input(Long.MAX_VALUE, threeStops())));
    }

    @Test
    void legacyTaskStartsProgressesAndEdits() throws Exception {
        String legacy = "[{\"latitude\":-6.2,\"longitude\":106.8},{\"latitude\":-6.21,\"longitude\":106.81}]";
        long id = insertTask(TaskStatus.PENDING.name(), legacy, null);
        assertNull(load(id).getDriverToken());

        service.start(id);
        service.applyPosition(id, position(STOP_1, 1000));
        assertEquals(new WaypointStatus(true, 1000L), statuses(load(id)).get(0));

        String unlabeledTail = "[{\"latitude\":-6.2,\"longitude\":106.8},{\"latitude\":-6.21,\"longitude\":106.81}]";
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.edit(input(id, unlabeledTail)));
        assertEquals("Waypoint label is required", error.getMessage());

        String labeledTail = "[{\"latitude\":-6.2,\"longitude\":106.8},"
                + "{\"latitude\":-6.21,\"longitude\":106.81,\"label\":\"Two\"}]";
        service.edit(input(id, labeledTail));
        Task task = load(id);
        assertEquals(new WaypointStatus(true, 1000L), statuses(task).get(0));
        assertTrue(task.getWaypoints().contains("\"label\":\"Two\""));
    }

    @Test
    void regenerateTokenRevokesOldToken() throws Exception {
        long id = insertTask(TaskStatus.IN_PROGRESS.name(), threeStops(),
                "[{\"reached\":true,\"reachedAt\":5},{\"reached\":false},{\"reached\":false}]");
        Task first = service.regenerateToken(id);
        String old = first.getDriverToken();
        Task before = load(id);

        Task task = service.regenerateToken(id);

        assertTrue(TaskTokens.isWellFormed(task.getDriverToken()));
        assertNotEquals(old, task.getDriverToken());
        assertEquals(task.getDriverToken(), load(id).getDriverToken());
        assertNull(storage.getObject(Task.class, new Request(
                new Columns.All(), new Condition.Equals("driverToken", old))));
        assertEquals(before.getStatus(), load(id).getStatus());
        assertEquals(before.getWaypointStatus(), load(id).getWaypointStatus());
        verify(connectionManager, times(2)).updateTask(eq(Set.of(userA)), any(Task.class));
        assertNull(service.regenerateToken(Long.MAX_VALUE));
    }

    @Test
    void removeDeletesRowAndPublishesRemovalToLinkedUsers() throws Exception {
        long id = insertTask(TaskStatus.PENDING.name());
        storage.addPermission(new Permission(User.class, userB, Task.class, id));

        service.remove(id);

        assertNull(load(id));
        verify(connectionManager).removeTask(Set.of(userA, userB), id);
    }

    @Test
    void lockedWritesAfterRemovePublishNothing() throws Exception {
        long id = insertTask(TaskStatus.IN_PROGRESS.name());

        service.remove(id);
        service.applyPosition(id, position(STOP_1, 1000));

        assertNull(service.markWaypointReached(id, 0));
        assertNull(service.edit(input(id, threeStops())));
        assertNull(service.cancel(id));
        assertNull(service.regenerateToken(id));
        verify(connectionManager, never()).updateTask(any(), any(Task.class));
    }

    @Test
    void publishFailureDoesNotFailSavedWrite() throws Exception {
        long id = insertTask(TaskStatus.PENDING.name());
        doThrow(new RuntimeException("socket down")).when(connectionManager).updateTask(any(), any(Task.class));

        Task task = service.start(id);

        assertEquals(TaskStatus.IN_PROGRESS.name(), task.getStatus());
        assertEquals(TaskStatus.IN_PROGRESS.name(), load(id).getStatus());
    }

}
