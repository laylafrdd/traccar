package org.traccar.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.traccar.model.Position;
import org.traccar.model.Task;
import org.traccar.storage.Storage;
import org.traccar.storage.query.Columns;
import org.traccar.storage.query.Condition;
import org.traccar.storage.query.Request;

class TaskProgressManagerTest {

    private final Storage storage = mock(Storage.class);
    private final TaskService taskService = mock(TaskService.class);
    private final TaskProgressManager manager = new TaskProgressManager(storage, taskService);

    private static Task task(long id) {
        Task task = new Task();
        task.setId(id);
        return task;
    }

    private static Position position() {
        Position position = new Position();
        position.setDeviceId(8);
        return position;
    }

    @Test
    void appliesPositionToEveryActiveTaskOfTheDevice() throws Exception {
        Position position = position();
        ArgumentCaptor<Request> captor = ArgumentCaptor.forClass(Request.class);
        when(storage.getObjects(eq(Task.class), captor.capture())).thenReturn(List.of(task(1), task(2)));

        manager.process(position);

        Request request = captor.getValue();
        assertInstanceOf(Columns.Include.class, request.getColumns());
        assertEquals(List.of("id"), request.getColumns().getColumns(Task.class, "set"));
        Condition.And and = assertInstanceOf(Condition.And.class, request.getCondition());
        Condition.Equals device = assertInstanceOf(Condition.Equals.class, and.getFirst());
        Condition.Equals status = assertInstanceOf(Condition.Equals.class, and.getSecond());
        assertEquals("deviceId", device.getColumn());
        assertEquals(8L, device.getValue());
        assertEquals("status", status.getColumn());
        assertEquals(Task.TaskStatus.IN_PROGRESS.name(), status.getValue());
        verify(taskService).applyPosition(1, position);
        verify(taskService).applyPosition(2, position);
    }

    @Test
    void failureOnOneTaskDoesNotBlockOthers() throws Exception {
        Position position = position();
        when(storage.getObjects(eq(Task.class), any(Request.class)))
                .thenReturn(List.of(task(1), task(2)));
        doThrow(new IllegalArgumentException("Invalid waypoints")).when(taskService).applyPosition(1, position);

        manager.process(position);

        verify(taskService).applyPosition(2, position);
    }

    @Test
    void ignoresMissingPosition() throws Exception {
        manager.process(null);

        verifyNoInteractions(storage, taskService);
    }

}
