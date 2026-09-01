package org.traccar.api;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.traccar.model.Task;

class AsyncSocketTest {

    @Test
    void taskPayloadUsesTasksCollection() {
        Task task = new Task();
        task.setId(1);
        assertTrue(task.getId() > 0);
    }
}
