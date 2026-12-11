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
import org.traccar.helper.LogAction;
import org.traccar.model.Device;
import org.traccar.model.ObjectOperation;
import org.traccar.model.Task;
import org.traccar.session.cache.CacheManager;
import org.traccar.storage.StorageException;
import org.traccar.task.TaskService;

import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.List;

@Path("tasks")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class TaskResource extends ExtendedObjectResource<Task> {

    @Inject
    private TaskService taskService;

    @Inject
    private CacheManager cacheManager;

    @Inject
    private LogAction actionLogger;

    @Context
    private HttpServletRequest request;

    public TaskResource() {
        super(Task.class, "name", List.of("name"));
    }

    @FunctionalInterface
    private interface TaskAction {
        Task apply() throws StorageException;
    }

    private Response perform(long id, TaskAction action) throws StorageException {
        permissionsService.checkPermission(Task.class, getUserId(), id);
        permissionsService.checkEdit(getUserId(), Task.class, false, false);
        return respond(action.apply());
    }

    private static Response respond(Task task) {
        if (task == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
        return Response.ok(task).build();
    }

    @POST
    @Path("/{id}/start")
    public Response startTask(@PathParam("id") long id) throws StorageException {
        return perform(id, () -> taskService.start(id));
    }

    @POST
    @Path("/{id}/complete")
    public Response completeTask(@PathParam("id") long id) throws StorageException {
        return perform(id, () -> taskService.complete(id));
    }

    @POST
    @Path("/{id}/cancel")
    public Response cancelTask(@PathParam("id") long id) throws StorageException {
        return perform(id, () -> taskService.cancel(id));
    }

    @POST
    @Path("/{id}/waypoints/{index}/reached")
    public Response markWaypointReached(
            @PathParam("id") long id, @PathParam("index") int index) throws StorageException {
        return perform(id, () -> taskService.markWaypointReached(id, index));
    }

    @POST
    @Path("/{id}/token")
    public Response regenerateToken(@PathParam("id") long id) throws StorageException {
        return perform(id, () -> taskService.regenerateToken(id));
    }

    @Override
    public Response add(Task task) throws Exception {
        permissionsService.checkPermission(Device.class, getUserId(), task.getDeviceId());
        taskService.prepareNew(task, getUserId());
        Response response = super.add(task);
        taskService.publish(task);
        return response;
    }

    @Override
    public Response update(Task task) throws Exception {
        long userId = getUserId();
        permissionsService.checkPermission(Task.class, userId, task.getId());
        permissionsService.checkEdit(userId, task, false, false);
        permissionsService.checkPermission(Device.class, userId, task.getDeviceId());
        Task saved = taskService.edit(task);
        if (saved == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
        actionLogger.edit(request, userId, saved);
        return Response.ok(saved).build();
    }

    @Override
    public Response remove(long id) throws Exception {
        long userId = getUserId();
        permissionsService.checkPermission(Task.class, userId, id);
        permissionsService.checkEdit(userId, Task.class, false, false);
        taskService.remove(id);
        cacheManager.invalidateObject(true, Task.class, id, ObjectOperation.DELETE);
        actionLogger.remove(request, userId, Task.class, id);
        return Response.noContent().build();
    }

}
