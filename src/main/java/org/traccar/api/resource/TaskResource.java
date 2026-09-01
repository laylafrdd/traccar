/*
 * Copyright 2016 - 2025 Anton Tananaev (anton@traccar.org)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.traccar.api.resource;

import org.traccar.api.ExtendedObjectResource;
import org.traccar.model.Task;
import org.traccar.model.Task.TaskStatus;
import org.traccar.model.Device;
import org.traccar.storage.Storage;
import org.traccar.storage.StorageException;
import org.traccar.storage.query.Condition;
import org.traccar.storage.query.Columns;
import org.traccar.storage.query.Request;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.Set;

@Path("tasks")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class TaskResource extends ExtendedObjectResource<Task> {

    @Inject
    private Storage storage;

    private final ObjectMapper objectMapper = new ObjectMapper();

    public TaskResource() {
        super(Task.class, "name", List.of("name"));
    }

    public static void validateTransition(String from, String to) {
        if ((TaskStatus.PENDING.name().equals(from)
                && Set.of(TaskStatus.IN_PROGRESS.name(), TaskStatus.CANCELLED.name()).contains(to))
                || (TaskStatus.IN_PROGRESS.name().equals(from)
                && Set.of(TaskStatus.COMPLETED.name(), TaskStatus.CANCELLED.name()).contains(to))) {
            return;
        }
        throw new IllegalArgumentException("Invalid task status transition");
    }

    public static void validateTask(Task task) throws Exception {
        if (task.getName() == null || task.getName().isBlank() || task.getDeviceId() <= 0
                || !Double.isFinite(task.getReachRadius()) || task.getReachRadius() <= 0) {
            throw new IllegalArgumentException("Invalid task fields");
        }
        List<Map<String, Object>> waypoints = new ObjectMapper().readValue(
                task.getWaypoints(), List.class);
        if (waypoints == null || waypoints.isEmpty()) {
            throw new IllegalArgumentException("At least one waypoint is required");
        }
        for (Map<String, Object> waypoint : waypoints) {
            if (!(waypoint.get("latitude") instanceof Number latitude)
                    || !(waypoint.get("longitude") instanceof Number longitude)
                    || !Double.isFinite(latitude.doubleValue()) || !Double.isFinite(longitude.doubleValue())
                    || latitude.doubleValue() < -90 || latitude.doubleValue() > 90
                    || longitude.doubleValue() < -180 || longitude.doubleValue() > 180) {
                throw new IllegalArgumentException("Invalid waypoint coordinates");
            }
        }
        if (task.getStatus() != null) {
            TaskStatus.valueOf(task.getStatus());
        }
    }

    public static void initializeWaypointStatus(Task task) throws Exception {
        List<?> waypoints = new ObjectMapper().readValue(task.getWaypoints(), List.class);
        List<Map<String, Object>> statuses = new ArrayList<>();
        for (int i = 0; i < waypoints.size(); i++) {
            statuses.add(new HashMap<>(Map.of("reached", false)));
        }
        task.setWaypointStatus(new ObjectMapper().writeValueAsString(statuses));
    }

    @POST
    @Path("/{id}/start")
    public Response startTask(@PathParam("id") long id) throws StorageException {
        permissionsService.checkPermission(Task.class, getUserId(), id);
        permissionsService.checkEdit(getUserId(), Task.class, false, false);
        Task task = storage.getObject(Task.class,
                new Request(new Columns.All(), new Condition.Equals("id", id)));
        if (task == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
        validateTransition(task.getStatus(), TaskStatus.IN_PROGRESS.name());
        task.setStatus(TaskStatus.IN_PROGRESS.name());
        storage.updateObject(task, new Request(
                new Columns.All(),
                new Condition.Equals("id", id)));
        return Response.ok(task).build();
    }

    @POST
    @Path("/{id}/complete")
    public Response completeTask(@PathParam("id") long id) throws StorageException {
        permissionsService.checkPermission(Task.class, getUserId(), id);
        permissionsService.checkEdit(getUserId(), Task.class, false, false);
        Task task = storage.getObject(Task.class,
                new Request(new Columns.All(), new Condition.Equals("id", id)));
        if (task == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
        validateTransition(task.getStatus(), TaskStatus.COMPLETED.name());
        task.setStatus(TaskStatus.COMPLETED.name());
        task.setCompletedAt(System.currentTimeMillis());
        storage.updateObject(task, new Request(
                new Columns.All(),
                new Condition.Equals("id", id)));
        return Response.ok(task).build();
    }

    @POST
    @Path("/{id}/cancel")
    public Response cancelTask(@PathParam("id") long id) throws StorageException {
        permissionsService.checkPermission(Task.class, getUserId(), id);
        permissionsService.checkEdit(getUserId(), Task.class, false, false);
        Task task = storage.getObject(Task.class,
                new Request(new Columns.All(), new Condition.Equals("id", id)));
        if (task == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
        validateTransition(task.getStatus(), TaskStatus.CANCELLED.name());
        task.setStatus(TaskStatus.CANCELLED.name());
        storage.updateObject(task, new Request(
                new Columns.All(),
                new Condition.Equals("id", id)));
        return Response.ok(task).build();
    }

    @POST
    @Path("/{id}/waypoints/{index}/reached")
    public Response markWaypointReached(
            @PathParam("id") long id,
            @PathParam("index") int index) throws StorageException {
        Task task = storage.getObject(Task.class,
                new Request(new Columns.All(), new Condition.Equals("id", id)));
        if (task == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        try {
            List<Object> statusList = objectMapper.readValue(
                task.getWaypointStatus() != null ? task.getWaypointStatus() : "[]",
                List.class
            );

            permissionsService.checkPermission(Task.class, getUserId(), id);
            permissionsService.checkEdit(getUserId(), Task.class, false, false);
            if (!TaskStatus.IN_PROGRESS.name().equals(task.getStatus())) {
                throw new IllegalArgumentException("Task is not in progress");
            }
            int activeIndex = 0;
            while (activeIndex < statusList.size()
                    && statusList.get(activeIndex) instanceof Map<?, ?> status
                    && Boolean.TRUE.equals(status.get("reached"))) {
                activeIndex++;
            }
            if (index == activeIndex && index >= 0 && index < statusList.size()) {
                Map<String, Object> waypointStatus = new HashMap<>();
                waypointStatus.put("reached", true);
                waypointStatus.put("reachedAt", System.currentTimeMillis());
                statusList.set(index, waypointStatus);
                task.setWaypointStatus(objectMapper.writeValueAsString(statusList));

                boolean allReached = statusList.stream()
                    .allMatch(s -> {
                        if (s instanceof Map) {
                            return ((Map<?, ?>) s).get("reached").equals(true);
                        }
                        return false;
                    });

                if (allReached) {
                    task.setStatus(TaskStatus.COMPLETED.name());
                    task.setCompletedAt(System.currentTimeMillis());
                }

                storage.updateObject(task, new Request(
                new Columns.All(),
                new Condition.Equals("id", id)));
            }
        } catch (Exception e) {
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                .entity(e.getMessage()).build();
        }

        return Response.ok(task).build();
    }

    @Override
    public Response add(Task task) throws Exception {
        validateTask(task);
        initializeWaypointStatus(task);
        task.setStatus(TaskStatus.PENDING.name());
        task.setCompletedAt(0);
        task.setCreatedBy(getUserId());
        task.setCreatedAt(System.currentTimeMillis());
        return super.add(task);
    }

    @Override
    public Response update(Task task) throws Exception {
        validateTask(task);
        Task existing = storage.getObject(Task.class,
                new Request(new Columns.All(), new Condition.Equals("id", task.getId())));
        if (existing == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
        task.setStatus(existing.getStatus());
        task.setCreatedBy(existing.getCreatedBy());
        task.setCreatedAt(existing.getCreatedAt());
        task.setCompletedAt(existing.getCompletedAt());
        initializeWaypointStatus(task);
        permissionsService.checkPermission(Device.class, getUserId(), task.getDeviceId());
        return super.update(task);
    }

}
