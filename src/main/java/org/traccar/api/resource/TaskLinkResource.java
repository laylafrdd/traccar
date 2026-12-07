package org.traccar.api.resource;

import org.traccar.model.Task;
import org.traccar.storage.Storage;
import org.traccar.storage.StorageException;
import org.traccar.storage.query.Columns;
import org.traccar.storage.query.Condition;
import org.traccar.storage.query.Request;
import org.traccar.task.TaskLinkView;
import org.traccar.task.TaskTokens;

import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Unauthenticated, read-only driver view of one task, addressed by its unguessable driver token.
 */
@Path("tasklinks")
@Produces(MediaType.APPLICATION_JSON)
public class TaskLinkResource {

    private static final String NO_STORE = "no-store";

    private final Storage storage;

    @Inject
    public TaskLinkResource(Storage storage) {
        this.storage = storage;
    }

    @PermitAll
    @GET
    @Path("{token}")
    public Response get(@PathParam("token") String token) throws StorageException {
        if (!TaskTokens.isWellFormed(token)) {
            return notFound();
        }
        Task task = storage.getObject(Task.class, new Request(
                new Columns.All(), new Condition.Equals("driverToken", token)));
        if (task == null) {
            return notFound();
        }
        return Response.ok(TaskLinkView.from(task)).header(HttpHeaders.CACHE_CONTROL, NO_STORE).build();
    }

    private static Response notFound() {
        return Response.status(Response.Status.NOT_FOUND).header(HttpHeaders.CACHE_CONTROL, NO_STORE).build();
    }

}
