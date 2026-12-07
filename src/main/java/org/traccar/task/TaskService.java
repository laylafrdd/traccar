package org.traccar.task;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.traccar.model.Permission;
import org.traccar.model.Position;
import org.traccar.model.Task;
import org.traccar.model.Task.TaskStatus;
import org.traccar.model.User;
import org.traccar.session.ConnectionManager;
import org.traccar.storage.Storage;
import org.traccar.storage.StorageException;
import org.traccar.storage.query.Columns;
import org.traccar.storage.query.Condition;
import org.traccar.storage.query.Request;
import org.traccar.task.TaskWaypoints.Waypoint;
import org.traccar.task.TaskWaypoints.WaypointStatus;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * The only writer of existing {@code tc_tasks} rows. Every mutation runs under a per-task lock, re-reads the row and
 * writes only its own columns, guarded by the status it read.
 */
@Singleton
public class TaskService {

    private static final int LOCK_COUNT = 64;

    private final Storage storage;
    private final ConnectionManager connectionManager;
    private final Object[] locks = new Object[LOCK_COUNT];

    @Inject
    public TaskService(Storage storage, ConnectionManager connectionManager) {
        this.storage = storage;
        this.connectionManager = connectionManager;
        for (int i = 0; i < locks.length; i++) {
            locks[i] = new Object();
        }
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

    public void prepareNew(Task task, long userId) {
        TaskWaypoints.validateTaskFields(task);
        List<Waypoint> waypoints = TaskWaypoints.canonicalize(TaskWaypoints.readWaypoints(task.getWaypoints()));
        TaskWaypoints.validate(waypoints, 0);
        task.setName(task.getName().trim());
        task.setWaypoints(TaskWaypoints.write(waypoints));
        task.setWaypointStatus(TaskWaypoints.write(unreached(waypoints.size())));
        task.setStatus(TaskStatus.PENDING.name());
        task.setCompletedAt(0);
        task.setCreatedBy(userId);
        task.setCreatedAt(System.currentTimeMillis());
        task.setDriverToken(TaskTokens.generate());
    }

    public Set<Long> findUserIds(long taskId) throws StorageException {
        return storage.getPermissions(User.class, 0, Task.class, taskId).stream()
                .map(Permission::getOwnerId)
                .collect(Collectors.toUnmodifiableSet());
    }

    public void publish(Task task) throws StorageException {
        connectionManager.updateTask(findUserIds(task.getId()), task);
    }

    public void publishRemoval(long taskId, Set<Long> userIds) {
        connectionManager.removeTask(userIds, taskId);
    }

    public Task start(long id) throws StorageException {
        return transition(id, TaskStatus.IN_PROGRESS, false);
    }

    public Task complete(long id) throws StorageException {
        return transition(id, TaskStatus.COMPLETED, true);
    }

    public Task cancel(long id) throws StorageException {
        return transition(id, TaskStatus.CANCELLED, false);
    }

    public Task markWaypointReached(long id, int index) throws StorageException {
        synchronized (lockFor(id)) {
            Task task = read(id);
            if (task == null) {
                return null;
            }
            if (!TaskStatus.IN_PROGRESS.name().equals(task.getStatus())) {
                throw new IllegalArgumentException("Task is not in progress");
            }
            List<WaypointStatus> statuses = statuses(task);
            int next = TaskWaypoints.reachedPrefix(statuses);
            if (index != next || next == statuses.size()) {
                throw new IllegalArgumentException("Waypoint is not the next unreached stop");
            }
            reach(task, statuses, next, System.currentTimeMillis());
            return task;
        }
    }

    public void applyPosition(long taskId, Position position) throws StorageException {
        synchronized (lockFor(taskId)) {
            Task task = read(taskId);
            if (task == null || !TaskStatus.IN_PROGRESS.name().equals(task.getStatus())
                    || !Double.isFinite(task.getReachRadius()) || task.getReachRadius() <= 0
                    || !validCoordinate(position.getLatitude(), 90) || !validCoordinate(position.getLongitude(), 180)) {
                return;
            }
            List<Waypoint> waypoints = TaskWaypoints.readWaypoints(task.getWaypoints());
            List<WaypointStatus> statuses = TaskWaypoints.readStatuses(task.getWaypointStatus(), waypoints.size());
            int next = TaskWaypoints.reachedPrefix(statuses);
            if (next == waypoints.size()) {
                return;
            }
            Waypoint waypoint = waypoints.get(next);
            if (waypoint.latitude() == null || waypoint.longitude() == null
                    || !TaskWaypoints.within(waypoint, position.getLatitude(), position.getLongitude(),
                            task.getReachRadius())) {
                return;
            }
            long reachedAt = position.getFixTime() != null
                    ? position.getFixTime().getTime() : System.currentTimeMillis();
            reach(task, statuses, next, reachedAt);
        }
    }

    public Task edit(Task input) throws StorageException {
        synchronized (lockFor(input.getId())) {
            Task existing = read(input.getId());
            if (existing == null) {
                return null;
            }
            if (TaskStatus.COMPLETED.name().equals(existing.getStatus())
                    || TaskStatus.CANCELLED.name().equals(existing.getStatus())) {
                throw new IllegalArgumentException("Task is read-only");
            }
            if (input.getDeviceId() != existing.getDeviceId()) {
                throw new IllegalArgumentException("Task device cannot be changed");
            }
            TaskWaypoints.validateTaskFields(input);
            List<Waypoint> submitted = TaskWaypoints.canonicalize(TaskWaypoints.readWaypoints(input.getWaypoints()));
            List<Waypoint> stored = TaskWaypoints.canonicalize(TaskWaypoints.readWaypoints(existing.getWaypoints()));
            List<WaypointStatus> statuses = TaskWaypoints.readStatuses(existing.getWaypointStatus(), stored.size());

            int locked = TaskStatus.IN_PROGRESS.name().equals(existing.getStatus())
                    ? TaskWaypoints.reachedPrefix(statuses) : 0;
            if (locked > 0) {
                if (submitted.size() <= locked) {
                    throw new IllegalArgumentException("At least one unreached waypoint is required");
                }
                if (!submitted.subList(0, locked).equals(stored.subList(0, locked))) {
                    throw new IllegalArgumentException("Reached waypoints cannot be changed");
                }
            }
            TaskWaypoints.validate(submitted, locked);

            List<WaypointStatus> updated = new ArrayList<>(statuses.subList(0, locked));
            updated.addAll(unreached(submitted.size() - locked));

            existing.setName(input.getName().trim());
            existing.setReachRadius(input.getReachRadius());
            existing.setWaypoints(TaskWaypoints.write(submitted));
            existing.setWaypointStatus(TaskWaypoints.write(updated));
            write(existing, existing.getStatus(), "name", "reachRadius", "waypoints", "waypointStatus");
            publish(existing);
            return existing;
        }
    }

    public Task regenerateToken(long id) throws StorageException {
        synchronized (lockFor(id)) {
            Task task = read(id);
            if (task == null) {
                return null;
            }
            task.setDriverToken(TaskTokens.generate());
            storage.updateObject(task, new Request(
                    new Columns.Include("driverToken"), new Condition.Equals("id", id)));
            publish(task);
            return task;
        }
    }

    private Task transition(long id, TaskStatus target, boolean complete) throws StorageException {
        synchronized (lockFor(id)) {
            Task task = read(id);
            if (task == null) {
                return null;
            }
            String previous = task.getStatus();
            validateTransition(previous, target.name());
            task.setStatus(target.name());
            if (complete) {
                task.setCompletedAt(System.currentTimeMillis());
                write(task, previous, "status", "completedAt");
            } else {
                write(task, previous, "status");
            }
            publish(task);
            return task;
        }
    }

    /** Marks stop {@code index} reached, completing the task on the last stop; caller holds the lock. */
    private void reach(Task task, List<WaypointStatus> statuses, int index, long reachedAt) throws StorageException {
        statuses.set(index, new WaypointStatus(true, reachedAt));
        task.setWaypointStatus(TaskWaypoints.write(statuses));
        if (index == statuses.size() - 1) {
            task.setStatus(TaskStatus.COMPLETED.name());
            task.setCompletedAt(reachedAt);
        }
        write(task, TaskStatus.IN_PROGRESS.name(), "waypointStatus", "status", "completedAt");
        publish(task);
    }

    private static List<WaypointStatus> statuses(Task task) {
        return TaskWaypoints.readStatuses(task.getWaypointStatus(),
                TaskWaypoints.readWaypoints(task.getWaypoints()).size());
    }

    private static List<WaypointStatus> unreached(int count) {
        return new ArrayList<>(Collections.nCopies(count, WaypointStatus.unreached()));
    }

    private static boolean validCoordinate(double value, double limit) {
        return Double.isFinite(value) && Math.abs(value) <= limit;
    }

    private Object lockFor(long id) {
        return locks[Math.floorMod(Long.hashCode(id), locks.length)];
    }

    private Task read(long id) throws StorageException {
        return storage.getObject(Task.class, new Request(new Columns.All(), new Condition.Equals("id", id)));
    }

    private void write(Task task, String expectedStatus, String... columns) throws StorageException {
        storage.updateObject(task, new Request(new Columns.Include(columns), new Condition.And(
                new Condition.Equals("id", task.getId()), new Condition.Equals("status", expectedStatus))));
    }

}
