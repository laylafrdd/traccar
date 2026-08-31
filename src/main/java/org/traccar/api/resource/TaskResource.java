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

    @POST
    @Path("/{id}/start")
    public Response startTask(@PathParam("id") long id) throws StorageException {
        Task task = storage.getObject(Task.class,
                new Request(new Columns.All(), new Condition.Equals("id", id)));
        if (task == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
        task.setStatus(TaskStatus.IN_PROGRESS.name());
        storage.updateObject(task, new Request(
                new Columns.All(),
                new Condition.Equals("id", id)));
        return Response.ok(task).build();
    }

    @POST
    @Path("/{id}/complete")
    public Response completeTask(@PathParam("id") long id) throws StorageException {
        Task task = storage.getObject(Task.class,
                new Request(new Columns.All(), new Condition.Equals("id", id)));
        if (task == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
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
        Task task = storage.getObject(Task.class,
                new Request(new Columns.All(), new Condition.Equals("id", id)));
        if (task == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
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

            if (index >= 0 && index < statusList.size()) {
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

}
