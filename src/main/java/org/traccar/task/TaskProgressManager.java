package org.traccar.task;

import org.traccar.model.Position;
import org.traccar.model.Task;
import org.traccar.storage.Storage;
import org.traccar.storage.StorageException;
import org.traccar.storage.query.Columns;
import org.traccar.storage.query.Condition;
import org.traccar.storage.query.Request;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.inject.Inject;

/**
 * Feeds incoming positions to the in-progress tasks of their device.
 */
public class TaskProgressManager {

    private static final Logger LOGGER = LoggerFactory.getLogger(TaskProgressManager.class);

    private final Storage storage;
    private final TaskService taskService;

    @Inject
    public TaskProgressManager(Storage storage, TaskService taskService) {
        this.storage = storage;
        this.taskService = taskService;
    }

    public void process(Position position) throws StorageException {
        if (position == null) {
            return;
        }
        for (Task task : storage.getObjects(Task.class, new Request(
                new Columns.Include("id"),
                new Condition.And(
                        new Condition.Equals("deviceId", position.getDeviceId()),
                        new Condition.Equals("status", Task.TaskStatus.IN_PROGRESS.name()))))) {
            try {
                taskService.applyPosition(task.getId(), position);
            } catch (Exception error) {
                LOGGER.warn("Failed to process task progress", error);
            }
        }
    }

}
