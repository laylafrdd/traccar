package org.traccar.api.resource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.traccar.model.Task;

class TaskResourceTest {

    @Test
    void permitsOnlySupportedStatusTransitions() {
        assertDoesNotThrow(() -> TaskResource.validateTransition(
                Task.TaskStatus.PENDING.name(), Task.TaskStatus.IN_PROGRESS.name()));
        assertDoesNotThrow(() -> TaskResource.validateTransition(
                Task.TaskStatus.IN_PROGRESS.name(), Task.TaskStatus.COMPLETED.name()));
        assertDoesNotThrow(() -> TaskResource.validateTransition(
                Task.TaskStatus.PENDING.name(), Task.TaskStatus.CANCELLED.name()));
        assertDoesNotThrow(() -> TaskResource.validateTransition(
                Task.TaskStatus.IN_PROGRESS.name(), Task.TaskStatus.CANCELLED.name()));

        assertThrows(IllegalArgumentException.class, () -> TaskResource.validateTransition(
                Task.TaskStatus.IN_PROGRESS.name(), Task.TaskStatus.IN_PROGRESS.name()));
        assertThrows(IllegalArgumentException.class, () -> TaskResource.validateTransition(
                Task.TaskStatus.COMPLETED.name(), Task.TaskStatus.CANCELLED.name()));
    }

    @Test
    void validatesTaskInputAndInitializesWaypointStatus() throws Exception {
        Task task = new Task();
        task.setName("delivery");
        task.setDeviceId(1);
        task.setWaypoints("[{\"latitude\":1,\"longitude\":2},{\"latitude\":3,\"longitude\":4}]");
        task.setReachRadius(50);

        TaskResource.validateTask(task);
        TaskResource.initializeWaypointStatus(task);

        assertTrue(task.getWaypointStatus().contains("\"reached\":false"));
        assertThrows(IllegalArgumentException.class, () -> {
            task.setReachRadius(0);
            TaskResource.validateTask(task);
        });
    }
}
