package org.traccar.api.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.traccar.model.Task;
import org.traccar.model.Task.TaskStatus;
import org.traccar.storage.DatabaseStorage;
import org.traccar.storage.Storage;
import org.traccar.storage.StorageException;
import org.traccar.storage.query.Columns;
import org.traccar.storage.query.Condition;
import org.traccar.storage.query.Request;
import org.traccar.task.TaskTestDatabase;
import org.traccar.task.TaskTokens;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

class TaskLinkResourceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String TWO_STOPS = "[{\"latitude\":-6.2,\"longitude\":106.8,\"label\":\"Depot\"},"
            + "{\"latitude\":-6.21,\"longitude\":106.81,\"label\":\"Customer\",\"note\":\"Gate B\"}]";

    private static DatabaseStorage storage;
    private static long deviceId;
    private static TaskLinkResource resource;

    @BeforeAll
    static void setUp() throws StorageException {
        storage = TaskTestDatabase.storage(TaskTestDatabase.create());
        deviceId = TaskTestDatabase.addDevice(storage, "task-link-device");
        resource = new TaskLinkResource(storage);
    }

    private static String addTask(TaskStatus status, String waypoints, String waypointStatus)
            throws StorageException {
        Task task = new Task();
        task.setName("Delivery");
        task.setDeviceId(deviceId);
        task.setStatus(status.name());
        task.setWaypoints(waypoints);
        task.setWaypointStatus(waypointStatus);
        task.setCreatedAt(System.currentTimeMillis());
        task.setDriverToken(TaskTokens.generate());
        task.setId(storage.addObject(task, new Request(new Columns.Exclude("id"))));
        return task.getDriverToken();
    }

    private static JsonNode body(Response response) throws Exception {
        return MAPPER.readTree(MAPPER.writeValueAsString(response.getEntity()));
    }

    private static Set<String> keys(JsonNode node) {
        Set<String> keys = new TreeSet<>();
        node.fieldNames().forEachRemaining(keys::add);
        return keys;
    }

    private static List<Boolean> reachedFlags(JsonNode json) {
        List<Boolean> flags = new ArrayList<>();
        json.get("waypoints").forEach(stop -> flags.add(stop.get("reached").asBoolean()));
        return flags;
    }

    private static void assertNotFound(Response response) {
        assertEquals(404, response.getStatus());
        assertNull(response.getEntity());
        assertEquals("no-store", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        assertEquals(Set.of(HttpHeaders.CACHE_CONTROL), response.getHeaders().keySet());
    }

    @Test
    void pendingTaskExposesOnlyDriverFields() throws Exception {
        String token = addTask(TaskStatus.PENDING, TWO_STOPS, null);

        Response response = resource.get(token);

        assertEquals(200, response.getStatus());
        assertEquals("no-store", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        JsonNode json = body(response);
        assertEquals(Set.of("name", "status", "waypoints"), keys(json));
        assertEquals("Delivery", json.get("name").asText());
        assertEquals("PENDING", json.get("status").asText());
        Set<String> allowed = Set.of("label", "note", "latitude", "longitude", "reached");
        assertEquals(2, json.get("waypoints").size());
        json.get("waypoints").forEach(stop -> assertTrue(allowed.containsAll(keys(stop)), keys(stop).toString()));
        assertEquals("Depot", json.get("waypoints").get(0).get("label").asText());
        assertFalse(json.get("waypoints").get(0).has("note"));
        assertEquals("Gate B", json.get("waypoints").get(1).get("note").asText());
        assertEquals(-6.21, json.get("waypoints").get(1).get("latitude").asDouble());
        assertEquals(106.81, json.get("waypoints").get(1).get("longitude").asDouble());
        String text = json.toString();
        for (String forbidden : List.of("\"id\"", "deviceId", "driverToken", "reachedAt", token)) {
            assertFalse(text.contains(forbidden), forbidden);
        }
    }

    @Test
    void inProgressTaskReportsReachedFlagsInOrder() throws Exception {
        String token = addTask(TaskStatus.IN_PROGRESS, TWO_STOPS,
                "[{\"reached\":true,\"reachedAt\":1700000000000},{\"reached\":false}]");

        JsonNode json = body(resource.get(token));

        assertEquals("IN_PROGRESS", json.get("status").asText());
        assertEquals(List.of(true, false), reachedFlags(json));
        assertFalse(json.toString().contains("reachedAt"));
    }

    @Test
    void finishedTasksOmitWaypoints() throws Exception {
        for (TaskStatus status : List.of(TaskStatus.COMPLETED, TaskStatus.CANCELLED)) {
            Response response = resource.get(addTask(status, TWO_STOPS, null));

            assertEquals(200, response.getStatus());
            JsonNode json = body(response);
            assertEquals(Set.of("name", "status"), keys(json));
            assertEquals(status.name(), json.get("status").asText());
        }
    }

    @Test
    void unknownWellFormedTokenIsNotFound() throws Exception {
        assertNotFound(resource.get(TaskTokens.generate()));
    }

    @Test
    void malformedTokensAreNotFound() throws Exception {
        assertNotFound(resource.get("abc"));
        assertNotFound(resource.get("abcdefghijklmnopqrstuvwxyz0123456789ABCDE.G"));
        assertNotFound(resource.get(null));
    }

    @Test
    void replacedTokenIsNotFound() throws Exception {
        String oldToken = addTask(TaskStatus.PENDING, TWO_STOPS, null);
        Task task = storage.getObject(Task.class, new Request(
                new Columns.All(), new Condition.Equals("driverToken", oldToken)));
        String newToken = TaskTokens.generate();
        task.setDriverToken(newToken);
        storage.updateObject(task, new Request(
                new Columns.Include("driverToken"), new Condition.Equals("id", task.getId())));

        assertNotFound(resource.get(oldToken));
        assertEquals(200, resource.get(newToken).getStatus());
    }

    @Test
    void legacyTaskWithoutLabelsOrStatusesIsServed() throws Exception {
        String token = addTask(TaskStatus.PENDING,
                "[{\"latitude\":-6.2,\"longitude\":106.8},{\"latitude\":-6.21,\"longitude\":106.81}]", null);

        Response response = resource.get(token);

        assertEquals(200, response.getStatus());
        JsonNode json = body(response);
        json.get("waypoints").forEach(stop -> {
            assertFalse(stop.has("label"));
            assertFalse(stop.has("note"));
        });
        assertEquals(List.of(false, false), reachedFlags(json));
    }

    @Test
    void storageFailureIsServiceUnavailable() throws Exception {
        Storage failing = mock(Storage.class);
        when(failing.getObject(eq(Task.class), any(Request.class))).thenThrow(new StorageException("down"));

        Response response = new TaskLinkResource(failing).get(TaskTokens.generate());

        assertEquals(503, response.getStatus());
        assertFalse(response.hasEntity());
        assertEquals("no-store", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
    }

    @Test
    void undecodableStoredWaypointsAreNotFound() throws Exception {
        assertNotFound(resource.get(addTask(TaskStatus.PENDING, "not json", null)));
    }

}
